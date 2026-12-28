package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import com.aipassly.proxy.common.CryptoUtil;
import com.aipassly.proxy.entity.AiAccount;
import com.aipassly.proxy.entity.EmailBox;
import com.aipassly.proxy.entity.MemberUser;
import com.aipassly.proxy.entity.Order;
import com.aipassly.proxy.entity.SmsNumber;
import com.aipassly.proxy.entity.Subscription;
import com.aipassly.proxy.entity.WalletLog;
import com.aipassly.proxy.repository.AiAccountRepository;
import com.aipassly.proxy.repository.EmailBoxRepository;
import com.aipassly.proxy.repository.MemberUserRepository;
import com.aipassly.proxy.repository.OrderRepository;
import com.aipassly.proxy.repository.SmsNumberRepository;
import com.aipassly.proxy.repository.SubscriptionRepository;
import com.aipassly.proxy.repository.WalletLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 会员自助服务：这是整个产品的正面。
 *
 * 会员登录自己的账号 -> 看我的凭据（邮箱 + 号码）-> 在自己设备上注册/登录 -> 卡验证码时点「取验证码」。
 *
 * 三条硬规则：
 *  1. 所有操作必须先校验归属，box.memberId 必须等于当前登录会员，不能只凭 id 就放行；
 *  2. 取码有次数上限（一次性号 5 次 / 租用号 30 次），超了转工单，防止一个号榨到底；
 *  3. 明文邮箱密码只在会员主动点「显示」时返回一次，且留痕。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PortalService {

    /** 一次性号只够过首次校验，多给几次是留给重试的余量 */
    private static final int CODE_LIMIT_ONE_TIME = 5;
    /** 租用号是会员后续所有二次验证的命脉，给足次数 */
    private static final int CODE_LIMIT_RENTAL = 30;

    private final MemberUserRepository memberRepo;
    private final EmailBoxRepository boxRepo;
    private final AiAccountRepository accountRepo;
    private final SmsNumberRepository numberRepo;
    private final OrderRepository orderRepo;
    private final SubscriptionRepository subRepo;
    private final WalletLogRepository walletRepo;
    private final EmailBoxService emailBoxService;
    private final SmsNumberService smsNumberService;
    private final ProvisionService provisionService;
    private final OrderService orderService;
    private final TicketService ticketService;
    private final CryptoUtil crypto;
    private final ChatGptSessionVerifier sessionVerifier;
    private final OpLogService opLog;

    /* ---------------- 当前会员 ---------------- */

    /** 从 JWT 的 subject（邮箱）反查当前会员，任何前台接口都从这里拿身份 */
    public MemberUser current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null) {
            throw new BizException(401, "登录已失效");
        }
        MemberUser m = memberRepo.findByEmail(auth.getName())
                .orElseThrow(() -> new BizException(401, "登录已失效"));
        if (!"ACTIVE".equals(m.getStatus())) {
            throw new BizException(403, "账号已被禁用，请联系客服");
        }
        return m;
    }

    public Map<String, Object> me() {
        MemberUser m = current();
        List<EmailBox> boxes = boxRepo.findByMemberId(m.getId());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", m.getId());
        res.put("email", m.getEmail());
        res.put("nickname", m.getNickname());
        res.put("balance", m.getBalance());
        res.put("expireAt", m.getExpireAt());
        res.put("status", m.getStatus());
        res.put("credentialCount", boxes.size());
        res.put("unusedCodeLimit", boxes.stream()
                .mapToInt(b -> Math.max(remainingCode(b), 0)).sum());
        res.put("lastLoginAt", m.getLastLoginAt());
        return res;
    }

    /* ---------------- 我的凭据 ---------------- */

    /**
     * 凭据列表：这是会员每天要看的页面。
     * 密码不在这里返回，必须单独点「显示」，避免整页明文被截图外传。
     */
    public List<Map<String, Object>> credentials() {
        MemberUser m = current();
        List<EmailBox> boxes = boxRepo.findByMemberId(m.getId());
        List<Map<String, Object>> list = new ArrayList<>();
        for (EmailBox b : boxes) {
            SmsNumber n = b.getSmsNumberId() == null ? null
                    : numberRepo.findById(b.getSmsNumberId()).orElse(null);
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("emailBoxId", b.getId());
            c.put("email", b.getAddress());
            c.put("status", b.getStatus());
            c.put("phone", b.getPhone());
            c.put("smsNumberId", b.getSmsNumberId());
            c.put("numberType", n == null ? null : n.getType());
            c.put("numberStatus", n == null ? null : n.getStatus());
            c.put("numberExpireAt", n == null ? null : n.getExpireAt());
            c.put("secondVerify", n != null && "RENTAL".equals(n.getType()));
            c.put("deliveredAt", b.getDeliveredAt());
            c.put("expireAt", b.getDeliveredAt() == null ? null : b.getDeliveredAt().plusDays(30));
            c.put("codeFetchCount", b.getCodeFetchCount());
            c.put("codeLimit", codeLimit(b));
            c.put("codeRemaining", Math.max(remainingCode(b), 0));
            c.put("lastMailAt", b.getLastMailAt());
            list.add(c);
        }
        return list;
    }

    /** 取邮箱验证码（会员自助）：次数校验 + 归属校验都在这里 */
    @Transactional
    public Map<String, Object> fetchMailCode(Long boxId) {
        EmailBox b = ownBox(boxId);
        int remaining = remainingCode(b);
        if (remaining <= 0) {
            throw new BizException("这个邮箱的取码次数已用完（上限 " + codeLimit(b)
                    + " 次）。请提交工单申请换号，客服核实后为你处理");
        }
        Map<String, Object> res = emailBoxService.fetchCode(b.getId());
        res.put("remaining", remaining - 1);
        res.put("codeLimit", codeLimit(b));
        opLog.log("MEMBER_FETCH_CODE", "email-box:" + b.getAddress(), "会员自助取码，剩余 " + (remaining - 1));
        return res;
    }

    /** 查号码短信（会员自助） */
    @Transactional
    public Map<String, Object> fetchSmsCode(Long boxId) {
        EmailBox b = ownBox(boxId);
        if (b.getSmsNumberId() == null) {
            throw new BizException("这个邮箱还没绑定号码");
        }
        SmsNumber n = numberRepo.findById(b.getSmsNumberId())
                .orElseThrow(() -> new BizException("号码记录不存在，请提交工单"));
        Map<String, Object> res = smsNumberService.poll(n.getId());
        res.put("phone", n.getPhone());
        res.put("numberType", n.getType());
        res.put("numberExpireAt", n.getExpireAt());
        return res;
    }

    /** 会员自助换号：一次性号收不到码/号被占用时，退旧号换新号，不用等客服 */
    @Transactional
    public Map<String, Object> changeNumber(Long boxId, String reason) {
        MemberUser m = current();
        return provisionService.changeNumberForBox(boxId, m.getId(), reason);
    }

    /** 显示邮箱明文密码：一次一取，留痕 */
    @Transactional
    public Map<String, Object> reveal(Long boxId) {
        EmailBox b = ownBox(boxId);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("email", b.getAddress());
        res.put("password", crypto.decrypt(b.getPasswordEnc()));
        res.put("tip", "这是邮箱登录密码，请勿转发给他人；平台不会主动向你索要此密码");
        opLog.log("MEMBER_REVEAL", "email-box:" + b.getAddress(), "会员查看明文密码");
        return res;
    }

    /* ---------------- 订单 / 余额 / 订阅 ---------------- */

    public List<Order> myOrders() {
        MemberUser m = current();
        return orderRepo.findByMemberIdOrderByIdDesc(m.getId());
    }

    /* ---------------- 我的账号资产（Gmail / Outlook / Apple ID） ---------------- */

    /**
     * 会员买到的账号类商品。
     * 密码不在这里返回，必须单独点「显示」，和邮箱凭据同一套规矩。
     */
    public List<Map<String, Object>> myAssets() {
        MemberUser m = current();
        List<Map<String, Object>> list = new ArrayList<>();
        for (AiAccount a : accountRepo.findByBuyerId(m.getId())) {
            if ("AVAILABLE".equals(a.getStatus())) {
                continue; // 还没发出去的库存不算会员资产
            }
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("accountId", a.getId());
            c.put("category", a.getCategory());
            c.put("account", a.getEmail());
            c.put("region", a.getRegion());
            c.put("status", a.getStatus());
            c.put("planName", a.getPlanName());
            c.put("expireAt", a.getExpireAt());
            c.put("remark", a.getRemark());
            list.add(c);
        }
        return list;
    }

    /** 显示账号明文密码：一次一取，留痕 */
    @Transactional
    public Map<String, Object> revealAsset(Long accountId) {
        MemberUser m = current();
        AiAccount a = accountRepo.findById(accountId).orElseThrow(() -> new BizException("账号不存在"));
        if (a.getBuyerId() == null || !a.getBuyerId().equals(m.getId())) {
            throw new BizException(403, "这不是你的账号");
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("account", a.getEmail());
        res.put("password", crypto.decrypt(a.getPasswordEnc()));
        res.put("category", a.getCategory());
        res.put("tip", "登录后请立即改密码并绑定你自己的辅助邮箱；平台不会主动向你索要密码");
        opLog.log("MEMBER_REVEAL_ASSET", "account:" + a.getEmail(), "会员查看账号密码");
        return res;
    }

    /** 校验客户提交的授权（accessToken 或整段 session JSON），只返回结果不落库 */
    public Map<String, Object> verifyAuth(String token) {
        ChatGptSessionVerifier.Result r = sessionVerifier.verify(token);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", r.status());
        m.put("usable", r.usable());
        m.put("email", r.email() == null ? "" : r.email());
        m.put("planType", r.planType() == null ? "" : r.planType());
        m.put("exp", r.exp() == null ? 0 : r.exp());
        m.put("note", r.note());
        return m;
    }

    @Transactional
    public Order createOrder(String planCode, String payType) {
        return createOrder(planCode, payType, null);
    }

    @Transactional
    public Order createOrder(String planCode, String payType, String targetAccount) {
        return createOrder(planCode, payType, targetAccount, null);
    }

    @Transactional
    public Order createOrder(String planCode, String payType, String targetAccount, String authToken) {
        MemberUser m = current();
        return orderService.create(m.getId(), planCode, payType, targetAccount, authToken);
    }

    @Transactional
    public Order payOrder(Long orderId) {
        MemberUser m = current();
        Order o = orderRepo.findById(orderId).orElseThrow(() -> new BizException("订单不存在"));
        if (!o.getMemberId().equals(m.getId())) {
            throw new BizException("无权操作该订单");
        }
        return orderService.pay(orderId);
    }

    @Transactional
    public void cancelOrder(Long orderId) {
        MemberUser m = current();
        Order o = orderRepo.findById(orderId).orElseThrow(() -> new BizException("订单不存在"));
        if (!o.getMemberId().equals(m.getId())) {
            throw new BizException("无权操作该订单");
        }
        orderService.cancel(orderId);
    }

    public Map<String, Object> wallet() {
        MemberUser m = current();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("balance", m.getBalance());
        List<WalletLog> logs = walletRepo.findTop50ByMemberIdOrderByIdDesc(m.getId());
        res.put("logs", logs);
        return res;
    }

    public List<Subscription> mySubscriptions() {
        return subRepo.findByMemberIdOrderByIdDesc(current().getId());
    }

    /* ---------------- 工单 ---------------- */

    public List<com.aipassly.proxy.entity.Ticket> myTickets() {
        return ticketService.myTickets(current().getId());
    }

    public com.aipassly.proxy.entity.Ticket submitTicket(Map<String, Object> body) {
        MemberUser m = current();
        Long orderId = body.get("orderId") == null ? null : Long.valueOf(String.valueOf(body.get("orderId")));
        Long emailBoxId = body.get("emailBoxId") == null ? null : Long.valueOf(String.valueOf(body.get("emailBoxId")));
        if (emailBoxId != null) {
            ownBox(emailBoxId); // 顺手校验归属
        }
        return ticketService.create(
                m.getId(),
                str(body.get("type")),
                str(body.get("title")),
                str(body.get("content")),
                orderId,
                emailBoxId,
                str(body.get("phone")),
                Boolean.parseBoolean(String.valueOf(body.get("urgent"))));
    }

    @Transactional
    public com.aipassly.proxy.entity.Ticket rateTicket(Long id, boolean satisfied) {
        return ticketService.rate(current().getId(), id, satisfied);
    }

    /* ---------------- 内部 ---------------- */

    /** 归属校验：所有以 id 进来拿别人数据的地方都必须先走这一步 */
    private EmailBox ownBox(Long boxId) {
        MemberUser m = current();
        EmailBox b = boxRepo.findById(boxId).orElseThrow(() -> new BizException("邮箱不存在"));
        if (b.getMemberId() == null || !b.getMemberId().equals(m.getId())) {
            throw new BizException(403, "这不是你的邮箱");
        }
        return b;
    }

    private int codeLimit(EmailBox b) {
        if (b.getSmsNumberId() == null) {
            return CODE_LIMIT_ONE_TIME;
        }
        return numberRepo.findById(b.getSmsNumberId())
                .map(n -> "RENTAL".equals(n.getType()) ? CODE_LIMIT_RENTAL : CODE_LIMIT_ONE_TIME)
                .orElse(CODE_LIMIT_ONE_TIME);
    }

    private int remainingCode(EmailBox b) {
        int used = b.getCodeFetchCount() == null ? 0 : b.getCodeFetchCount();
        return codeLimit(b) - used;
    }

    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
