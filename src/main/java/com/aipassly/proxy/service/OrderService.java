package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import com.aipassly.proxy.common.CryptoUtil;
import com.aipassly.proxy.entity.MemberUser;
import com.aipassly.proxy.entity.Order;
import com.aipassly.proxy.entity.Plan;
import com.aipassly.proxy.entity.Subscription;
import com.aipassly.proxy.entity.WalletLog;
import com.aipassly.proxy.repository.MemberUserRepository;
import com.aipassly.proxy.repository.OrderRepository;
import com.aipassly.proxy.repository.PlanRepository;
import com.aipassly.proxy.repository.SubscriptionRepository;
import com.aipassly.proxy.repository.WalletLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;

/**
 * 订单：下单 -> 支付（余额/模拟） -> 生成订阅；退款反向冲
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository repo;
    private final PlanRepository planRepo;
    private final MemberUserRepository memberRepo;
    private final SubscriptionRepository subRepo;
    private final WalletLogRepository walletRepo;
    private final OpLogService opLog;
    private final ProvisionService provisionService;
    private final CryptoUtil crypto;
    private final ChatGptSessionVerifier sessionVerifier;

    public Page<Order> page(String kw, String status, int page, int size) {
        return repo.search(kw, status, PageRequest.of(Math.max(page - 1, 0), size));
    }

    public Order get(Long id) {
        return repo.findById(id).orElseThrow(() -> new BizException("订单不存在"));
    }

    /** 下单（前台调用）：用余额直接支付 */
    @Transactional
    public Order create(Long memberId, String planCode, String payType) {
        return create(memberId, planCode, payType, null, null);
    }

    @Transactional
    public Order create(Long memberId, String planCode, String payType, String targetAccount) {
        return create(memberId, planCode, payType, targetAccount, null);
    }

    /**
     * 下单（完整）。
     *
     * @param targetAccount 代充类必填：客户自己的 ChatGPT 账号邮箱
     * @param authToken     代充类必填：客户从 chatgpt.com/api/auth/session 拿到的 accessToken
     *                      （上游代充必须有这个登录授权，否则充不了；只用于本次代充）
     */
    @Transactional
    public Order create(Long memberId, String planCode, String payType, String targetAccount, String authToken) {
        MemberUser m = memberRepo.findById(memberId).orElseThrow(() -> new BizException("会员不存在"));
        Plan p = planRepo.findByCode(planCode).orElseThrow(() -> new BizException("套餐不存在"));
        if (!"ON".equals(p.getStatus())) {
            throw new BizException("该套餐已下架");
        }
        String category = p.getCategory() == null ? "CHATGPT" : p.getCategory();
        String account = targetAccount == null ? null : targetAccount.trim();
        String token = authToken == null ? null : authToken.trim();
        ChatGptSessionVerifier.Result authResult = null;

        if ("TOPUP".equals(p.getFulfillMode())) {
            if ("CHATGPT".equals(category)) {
                // 授权是硬门槛：先校验真的能用，再谈下单
                if (token == null || token.isBlank()) {
                    throw new BizException("还差一步账号授权：打开 chatgpt.com/api/auth/session，把整段内容复制粘贴进来");
                }
                authResult = sessionVerifier.verify(token);
                if (!sessionVerifier.acceptable(authResult)) {
                    throw new BizException("授权不可用：" + authResult.note());
                }
                // 以授权里的邮箱为准：客户手填的邮箱容易打错一个字，充错号不可逆
                if (authResult.email() != null && !authResult.email().isBlank()) {
                    account = authResult.email();
                }
            }
            if (account == null || account.isBlank()) {
                throw new BizException("请填写要充值的账号");
            }
            if (!account.contains("@") || account.length() < 6) {
                throw new BizException("账号格式不对，请填写完整邮箱");
            }
        }

        Order o = new Order();
        o.setOrderNo("PO" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMddHHmmss"))
                + UUID.randomUUID().toString().substring(0, 4));
        o.setMemberId(m.getId());
        o.setMemberEmail(m.getEmail());
        o.setPlanId(p.getId());
        o.setPlanName(p.getName());
        o.setCategory(category);
        o.setAmount(p.getPrice());
        o.setCost(p.getCost());
        o.setTargetAccount(account == null || account.isBlank() ? null : account);
        if (token != null && !token.isBlank()) {
            o.setAuthTokenEnc(crypto.encrypt(token));
            o.setAuthAt(LocalDateTime.now());
            if (authResult != null) {
                o.setAuthStatus(authResult.status());
                o.setAuthCheckedAt(LocalDateTime.now());
                o.setAuthPlanType(authResult.planType());
            }
        }
        // 会员端只有余额支付这一种真实支付方式；线下转账渠道不存在，一律拒绝，
        // 避免生成一堆永远等不来收款的 PENDING 脏单
        if (payType != null && !"BALANCE".equals(payType)) {
            throw new BizException("会员端只支持余额支付，请先充值后再下单");
        }
        o.setPayType("BALANCE");
        o.setStatus("PENDING");
        repo.save(o);
        pay(o.getId());
        return repo.findById(o.getId()).orElse(o);
    }

    /**
     * 后台取代充授权凭据（明文）：运营要把它交给上游下单。
     * 每次查看都留痕，方便出问题追溯。
     */
    @Transactional
    public Map<String, Object> revealAuth(Long orderId) {
        Order o = get(orderId);
        if (o.getAuthTokenEnc() == null || o.getAuthTokenEnc().isBlank()) {
            throw new BizException("这单没拿到客户授权：让客户在套餐页选「代充到我的号」，点「去拿账号授权」后重新下单");
        }
        String plain = crypto.decrypt(o.getAuthTokenEnc());
        opLog.log("REVEAL_AUTH", "order:" + o.getOrderNo(), "查看代充授权 " + o.getTargetAccount());
        return Map.of(
                "orderNo", o.getOrderNo(),
                "account", o.getTargetAccount() == null ? "" : o.getTargetAccount(),
                "accessToken", plain,
                "authAt", o.getAuthAt() == null ? "" : o.getAuthAt().toString(),
                "authStatus", o.getAuthStatus() == null ? "" : o.getAuthStatus(),
                "authPlanType", o.getAuthPlanType() == null ? "" : o.getAuthPlanType(),
                "authCheckedAt", o.getAuthCheckedAt() == null ? "" : o.getAuthCheckedAt().toString()
        );
    }

    /** 后台重新校验某单的授权是否还有效（客户可能中途登出了） */
    @Transactional
    public Map<String, Object> recheckAuth(Long orderId) {
        Order o = get(orderId);
        if (o.getAuthTokenEnc() == null || o.getAuthTokenEnc().isBlank()) {
            throw new BizException("这单没拿到客户授权：让客户在套餐页选「代充到我的号」，点「去拿账号授权」后重新下单");
        }
        String plain = crypto.decrypt(o.getAuthTokenEnc());
        ChatGptSessionVerifier.Result r = sessionVerifier.verify(plain);
        o.setAuthStatus(r.status());
        o.setAuthCheckedAt(LocalDateTime.now());
        if (r.planType() != null) {
            o.setAuthPlanType(r.planType());
        }
        repo.save(o);
        opLog.log("RECHECK_AUTH", "order:" + o.getOrderNo(), "重新校验授权：" + r.status() + " " + r.note());
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("orderNo", o.getOrderNo());
        m.put("account", o.getTargetAccount() == null ? "" : o.getTargetAccount());
        m.put("accessToken", plain);
        m.put("authAt", o.getAuthAt() == null ? "" : o.getAuthAt().toString());
        m.put("authStatus", r.status());
        m.put("authPlanType", r.planType() == null ? "" : r.planType());
        m.put("authCheckedAt", o.getAuthCheckedAt().toString());
        m.put("authNote", r.note());
        return m;
    }

    /** 确认收款：扣余额（余额支付时）并生成订阅 */
    @Transactional
    public Order pay(Long orderId) {
        Order o = get(orderId);
        if (!"PENDING".equals(o.getStatus())) {
            throw new BizException("订单状态不允许支付：" + o.getStatus());
        }
        MemberUser m = memberRepo.findById(o.getMemberId()).orElseThrow(() -> new BizException("会员不存在"));
        Plan p = planRepo.findById(o.getPlanId()).orElseThrow(() -> new BizException("套餐不存在"));

        if ("BALANCE".equals(o.getPayType())) {
            BigDecimal before = m.getBalance() == null ? BigDecimal.ZERO : m.getBalance();
            if (before.compareTo(o.getAmount()) < 0) {
                throw new BizException("余额不足");
            }
            BigDecimal after = before.subtract(o.getAmount());
            m.setBalance(after);
            WalletLog l = new WalletLog();
            l.setMemberId(m.getId());
            l.setMemberEmail(m.getEmail());
            l.setType("CONSUME");
            l.setAmount(o.getAmount().negate());
            l.setBeforeBalance(before);
            l.setAfterBalance(after);
            l.setRemark("订单 " + o.getOrderNo());
            walletRepo.save(l);
        }

        o.setStatus("PAID");
        o.setPaidAt(LocalDateTime.now());
        o.setCost(p.getCost());
        repo.save(o);

        String category = p.getCategory() == null ? "CHATGPT" : p.getCategory();
        String fulfillMode = p.getFulfillMode() == null ? "STOCK" : p.getFulfillMode();

        // 只有 ChatGPT 会员类才生成订阅；买邮箱号 / Apple ID 属于买账号，不产生会员期
        if ("CHATGPT".equals(category)) {
            Subscription s = new Subscription();
            s.setMemberId(m.getId());
            s.setMemberEmail(m.getEmail());
            s.setPlanId(p.getId());
            s.setPlanName(p.getName());
            s.setStartAt(LocalDateTime.now());
            s.setEndAt(LocalDateTime.now().plusDays(p.getDays()));
            s.setStatus("ACTIVE");
            s.setOrderId(o.getId());
            subRepo.save(s);

            LocalDateTime end = s.getEndAt();
            if (m.getExpireAt() == null || m.getExpireAt().isBefore(end)) {
                m.setExpireAt(end);
            }
            if ("API".equals(p.getType()) && p.getTokenQuota() != null && p.getTokenQuota() > 0) {
                m.setApiQuota((m.getApiQuota() == null ? 0L : m.getApiQuota()) + p.getTokenQuota());
            }
            memberRepo.save(m);
        }

        if ("TOPUP".equals(fulfillMode)) {
            // 代充：等运营去上游充值，充完在订单页点「完成充值」
            o.setFulfillStatus("WAIT_TOPUP");
            String unverified = "UNVERIFIED".equals(o.getAuthStatus()) ? "（授权未联网校验，去上游前先确认一次）" : "";
            o.setFulfillNote("待充值到 " + o.getTargetAccount() + unverified);
            repo.save(o);
            opLog.log("PAY_TOPUP", "order:" + o.getOrderNo(), "待代充 " + o.getTargetAccount() + " 授权状态 " + o.getAuthStatus());
            return repo.findById(o.getId()).orElse(o);
        }

        if (!"CHATGPT".equals(category)) {
            // 买账号：直接从账号池按品类发一个
            try {
                Map<String, Object> res = provisionService.deliverStockAccount(m.getId(), o.getId(), p);
                o.setFulfillStatus("DONE");
                o.setFulfillNote("已发放 " + res.get("account"));
            } catch (Exception e) {
                o.setFulfillStatus("WAIT_STOCK");
                o.setFulfillNote("已支付，待补发：" + e.getMessage());
                opLog.log("PROVISION_STOCK_FAIL", "order:" + o.getOrderNo(), e.getMessage());
            }
            repo.save(o);
            opLog.log("PAY", "order:" + o.getOrderNo(), "确认收款 " + o.getAmount());
            return repo.findById(o.getId()).orElse(o);
        }

        // ChatGPT 成品号（邮箱 + 号码）：付款后立刻从库存里配一个，会员端「我的凭据」马上能看到
        // 交付失败不影响支付结果：rollback 只回滚交付自身，原因写进订单备注给运营看
        if (p.getType() != null && !"API".equals(p.getType())) {
            try {
                int rentDays = "RENTAL".equals(p.getType()) ? (p.getDays() == null ? 30 : p.getDays()) : 0;
                provisionService.deliverForOrder(m.getId(), o.getId(), p.getType(), rentDays);
                o.setFulfillStatus("DONE");
            } catch (Exception e) {
                o.setFulfillStatus("WAIT_STOCK");
                o.setFulfillNote("已支付，待补发：" + e.getMessage());
                repo.save(o);
                opLog.log("PROVISION_FAIL", "order:" + o.getOrderNo(), "自动交付失败：" + e.getMessage());
            }
        }

        opLog.log("PAY", "order:" + o.getOrderNo(), "确认收款 " + o.getAmount());
        return repo.findById(o.getId()).orElse(o);
    }

    public Order completeTopup(Long orderId, BigDecimal cost, String note) {
        return completeTopup(orderId, cost, note, null, null, null);
    }

    /**
     * 代充完成：运营在上游充好后点这里。
     * 交付信息必须落清楚：充到哪个号、哪一档、上游哪家、上游单号、什么时候充完、会员到哪天到期。
     * 这些字段既是给客户看的交付凭证，也是售后和上游对账的唯一依据。
     */
    @Transactional
    public Order completeTopup(Long orderId, BigDecimal cost, String note,
                               String supplier, String upstreamOrderNo, LocalDateTime endAt) {
        Order o = get(orderId);
        if (!"PAID".equals(o.getStatus())) {
            throw new BizException("只有已支付订单才能标记充值完成");
        }
        if (!"WAIT_TOPUP".equals(o.getFulfillStatus())) {
            throw new BizException("该订单不在待充值状态（当前：" + o.getFulfillStatus() + "）");
        }
        if (o.getTargetAccount() == null || o.getTargetAccount().isBlank()) {
            throw new BizException("这单没有充值账号，不能标记完成");
        }
        if (cost != null) {
            o.setCost(cost);
        }
        LocalDateTime now = LocalDateTime.now();
        Plan p = planRepo.findById(o.getPlanId()).orElse(null);
        int days = (p != null && p.getDays() != null) ? p.getDays() : 30;
        o.setTopupAt(now);
        o.setTopupEndAt(endAt != null ? endAt : now.plusDays(days));
        o.setTopupSupplier(blankToNull(supplier));
        o.setUpstreamOrderNo(blankToNull(upstreamOrderNo));
        o.setFulfillStatus("DONE");
        String auto = "已充 " + o.getTargetAccount() + " · " + (p == null ? "" : p.getName())
                + " · 到期 " + o.getTopupEndAt().toLocalDate();
        o.setFulfillNote(note == null || note.isBlank() ? auto : note);
        repo.save(o);
        opLog.log("TOPUP_DONE", "order:" + o.getOrderNo(),
                "完成代充 " + o.getTargetAccount() + " 上游 " + (supplier == null ? "-" : supplier)
                        + " 单号 " + (upstreamOrderNo == null ? "-" : upstreamOrderNo));
        return o;
    }

    private String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    /** 到货补发（库存类订单缺货时） */
    @Transactional
    public Order redeliver(Long orderId) {
        Order o = get(orderId);
        if (!"PAID".equals(o.getStatus())) {
            throw new BizException("只有已支付订单才能补发");
        }
        Plan p = planRepo.findById(o.getPlanId()).orElseThrow(() -> new BizException("套餐不存在"));
        if ("TOPUP".equals(p.getFulfillMode())) {
            throw new BizException("代充订单请点「完成充值」，不是补发");
        }
        try {
            Map<String, Object> res = provisionService.deliverStockAccount(o.getMemberId(), o.getId(), p);
            o.setFulfillStatus("DONE");
            o.setFulfillNote("已补发 " + res.get("account"));
        } catch (Exception e) {
            o.setFulfillStatus("WAIT_STOCK");
            o.setFulfillNote("补发失败：" + e.getMessage());
        }
        repo.save(o);
        return o;
    }

    /** 退款：退余额 + 订单置 REFUNDED */
    @Transactional
    public Order refund(Long orderId, String remark) {
        Order o = get(orderId);
        if (!"PAID".equals(o.getStatus())) {
            throw new BizException("只有已支付订单可退款");
        }
        MemberUser m = memberRepo.findById(o.getMemberId()).orElse(null);
        if (m != null) {
            BigDecimal before = m.getBalance() == null ? BigDecimal.ZERO : m.getBalance();
            BigDecimal after = before.add(o.getAmount());
            m.setBalance(after);
            memberRepo.save(m);

            WalletLog l = new WalletLog();
            l.setMemberId(m.getId());
            l.setMemberEmail(m.getEmail());
            l.setType("REFUND");
            l.setAmount(o.getAmount());
            l.setBeforeBalance(before);
            l.setAfterBalance(after);
            l.setRemark("退款 " + o.getOrderNo() + (remark == null ? "" : " / " + remark));
            walletRepo.save(l);
        }
        // 退款即回收：已交付的邮箱/号码/账号一并作废，一次性号向上游退单，避免继续被使用
        String reclaim = "";
        try {
            Map<String, Object> r = provisionService.reclaimByOrder(orderId);
            reclaim = "；已回收 邮箱" + r.get("mailboxes") + " 号码" + r.get("numbers") + " 账号" + r.get("accounts");
        } catch (Exception e) {
            log.warn("订单 {} 退款回收失败：{}", o.getOrderNo(), e.getMessage());
            reclaim = "；资源回收失败：" + e.getMessage() + "（请在凭据页手工作废）";
        }
        o.setStatus("REFUNDED");
        o.setRefundAt(LocalDateTime.now());
        o.setRemark(remark);
        repo.save(o);
        opLog.log("REFUND", "order:" + o.getOrderNo(), "退款 " + o.getAmount());
        return o;
    }

    /** 手工补单（线下收款场景）：置交易号后复用 pay 的履约链路 */
    @Transactional
    public Order markPaid(Long orderId, String tradeNo) {
        Order o = get(orderId);
        if (!"PENDING".equals(o.getStatus())) {
            throw new BizException("只有待支付订单可确认");
        }
        o.setTradeNo(tradeNo);
        repo.save(o);
        opLog.log("PAY", "order:" + o.getOrderNo(), "手工确认收款，交易号 " + tradeNo);
        return pay(orderId);
    }

    public void cancel(Long orderId) {
        Order o = get(orderId);
        if (!"PENDING".equals(o.getStatus())) {
            throw new BizException("只有待支付订单可取消");
        }
        o.setStatus("CANCELLED");
        repo.save(o);
        opLog.log("CANCEL", "order:" + o.getOrderNo(), "取消订单");
    }
}
