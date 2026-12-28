package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import com.aipassly.proxy.common.CryptoUtil;
import com.aipassly.proxy.entity.AiAccount;
import com.aipassly.proxy.entity.EmailBox;
import com.aipassly.proxy.entity.MemberUser;
import com.aipassly.proxy.entity.Order;
import com.aipassly.proxy.entity.Plan;
import com.aipassly.proxy.entity.SmsNumber;
import com.aipassly.proxy.repository.AiAccountRepository;
import com.aipassly.proxy.repository.OrderRepository;
import com.aipassly.proxy.repository.PlanRepository;
import com.aipassly.proxy.repository.EmailBoxRepository;
import com.aipassly.proxy.repository.MemberUserRepository;
import com.aipassly.proxy.repository.SmsNumberRepository;
import com.aipassly.proxy.service.sms.SmsProviderRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 交付：把「邮箱 + 号码」组装成一份可直接登录的凭据包，绑到会员/订单上。
 *
 * 这里的边界必须守住：
 *   平台只交付凭据 + 代收验证码，登录/注册动作永远由会员自己在他的设备上完成。
 *   平台不做浏览器自动化去跑注册链路（既绕不过人机验证，性质也变了）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProvisionService {

    private final EmailBoxRepository boxRepo;
    private final SmsNumberRepository numberRepo;
    private final SmsProviderRegistry smsRegistry;
    private final MemberUserRepository memberRepo;
    private final AiAccountRepository accountRepo;
    private final CryptoUtil crypto;
    private final OpLogService opLog;
    private final OrderRepository orderRepo;
    private final PlanRepository planRepo;

    private static String categoryLabel(String category) {
        return switch (category == null ? "" : category) {
            case "GMAIL" -> "Gmail 账号";
            case "OUTLOOK" -> "Outlook 账号";
            case "APPLE_ID" -> "Apple ID";
            default -> "ChatGPT 账号";
        };
    }

    /**
     * 自动交付：从库存里挑一个邮箱 + 一个号码，绑给会员。
     *
     * @param rentDays 大于 0 表示给租用号（二次验证能力），否则给一次性号
     */
    @Transactional
    public Map<String, Object> autoAssign(Long memberId, Long orderId, int rentDays) {
        MemberUser member = memberRepo.findById(memberId)
                .orElseThrow(() -> new BizException("会员不存在"));
        EmailBox box = pickUnusedBox();
        SmsNumber number = pickNumber(rentDays);
        return bind(box, number, member, orderId);
    }

    /**
     * 订单支付成功后自动交付（支付事务内调用）。
     * REQUIRES_NEW：交付失败只回滚交付自己，不影响已扣款/已生成订阅的支付事务，
     * 外层 catch 住异常把原因写进订单 remark，运营在订单页能看到"已支付，待补发：xxx"。
     *
     * @param planType ONCE 配一次性号 / RENTAL 配长期号 / MAIL 只给邮箱
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Map<String, Object> deliverForOrder(Long memberId, Long orderId, String planType, int rentDays) {
        if ("MAIL".equals(planType)) {
            MemberUser member = memberRepo.findById(memberId).orElseThrow(() -> new BizException("会员不存在"));
            EmailBox box = pickUnusedBox();
            return bind(box, null, member, orderId);
        }
        return autoAssign(memberId, orderId, "RENTAL".equals(planType) ? Math.max(rentDays, 1) : 0);
    }

    /**
     * 按品类从账号池发放（Gmail / Outlook / Apple ID 这类「买账号」的商品）。
     *
     * REQUIRES_NEW：库存不够只回滚这一笔交付，不影响已完成的支付。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Map<String, Object> deliverStockAccount(Long memberId, Long orderId, Plan plan) {
        MemberUser member = memberRepo.findById(memberId)
                .orElseThrow(() -> new BizException("会员不存在"));
        String category = plan.getCategory() == null ? "CHATGPT" : plan.getCategory();
        List<AiAccount> list = accountRepo.pickByCategory(category, LocalDateTime.now(), PageRequest.of(0, 1));
        if (list.isEmpty()) {
            throw new BizException(categoryLabel(category) + "库存不足，已标记「待补发」，到货后自动发放");
        }
        AiAccount a = list.get(0);
        LocalDateTime now = LocalDateTime.now();
        a.setStatus("IN_USE");
        a.setBuyerId(member.getId());
        a.setBuyerEmail(member.getEmail());
        a.setPlanId(plan.getId());
        a.setPlanName(plan.getName());
        int days = plan.getDays() == null || plan.getDays() <= 0 ? 30 : plan.getDays();
        a.setOrderId(orderId);
        a.setExpireAt(now.plusDays(days));
        accountRepo.save(a);

        opLog.log("PROVISION_STOCK", "account:" + a.getEmail(),
                "发放 " + categoryLabel(category) + " 给 " + member.getEmail());

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("category", category);
        m.put("accountId", a.getId());
        m.put("account", a.getEmail());
        m.put("password", crypto.decrypt(a.getPasswordEnc()));
        m.put("region", a.getRegion());
        m.put("expireAt", a.getExpireAt());
        return m;
    }

    /** 补发：对已支付但当时没库存的订单，人工再触发一次交付（幂等：已交付的订单直接拒绝） */    @Transactional
    public Map<String, Object> deliverByOrderId(Long orderId) {
        Order o = orderRepo.findById(orderId).orElseThrow(() -> new BizException("订单不存在"));
        if (!"PAID".equals(o.getStatus())) {
            throw new BizException("只有已支付订单才能交付");
        }
        if (boxRepo.existsByOrderId(orderId)) {
            throw new BizException("该订单已经交付过，凭据在会员的「我的凭据」里");
        }
        Plan p = planRepo.findById(o.getPlanId()).orElseThrow(() -> new BizException("套餐不存在"));
        int rentDays = p.getDays() == null ? 30 : p.getDays();
        Map<String, Object> res = deliverForOrder(o.getMemberId(), orderId, p.getType(), rentDays);
        o.setRemark("已补发交付：" + res.get("email"));
        orderRepo.save(o);
        return res;
    }

    /** 指定邮箱 + 指定号码交付（客服手工换号、补发走这个） */
    @Transactional
    public Map<String, Object> manualAssign(Long emailBoxId, Long smsNumberId, Long memberId, Long orderId) {
        MemberUser member = memberRepo.findById(memberId)
                .orElseThrow(() -> new BizException("会员不存在"));
        EmailBox box = boxRepo.findById(emailBoxId).orElseThrow(() -> new BizException("邮箱不存在"));
        SmsNumber number = numberRepo.findById(smsNumberId).orElseThrow(() -> new BizException("号码不存在"));
        return bind(box, number, member, orderId);
    }

    /** 只换号，不动邮箱：号码失效/被回收时最常用的一次操作 */
    @Transactional
    public Map<String, Object> rebindNumber(Long emailBoxId, Long newNumberId) {
        EmailBox box = boxRepo.findById(emailBoxId).orElseThrow(() -> new BizException("邮箱不存在"));
        if (!"BOUND".equals(box.getStatus()) && !"DELIVERED".equals(box.getStatus())) {
            throw new BizException("该邮箱还没交付，不能换号");
        }
        SmsNumber number = numberRepo.findById(newNumberId).orElseThrow(() -> new BizException("号码不存在"));
        if (!"ACTIVE".equals(number.getStatus())) {
            throw new BizException("新号码当前不可用（" + number.getStatus() + "）");
        }
        // 老号解绑并置失效，避免一个号挂在多个会员上
        if (box.getSmsNumberId() != null) {
            numberRepo.findById(box.getSmsNumberId()).ifPresent(old -> {
                if ("ACTIVE".equals(old.getStatus()) || "PENDING".equals(old.getStatus())) {
                    old.setStatus("EXPIRED");
                    old.setEmailBoxId(null);
                    numberRepo.save(old);
                }
            });
        }
        number.setEmailBoxId(box.getId());
        number.setMemberId(box.getMemberId());
        number.setOrderId(box.getOrderId());
        numberRepo.save(number);

        box.setSmsNumberId(number.getId());
        box.setPhone(number.getPhone());
        box.setBoundAt(LocalDateTime.now());
        boxRepo.save(box);
        opLog.log("REBIND", "email-box:" + box.getAddress(), "换号 -> " + number.getPhone());
        return credential(box, number);
    }

    /** 会员自己查已交付的凭据（列表，脱敏；明文走 reveal） */
    public List<EmailBox> myBoxes(Long memberId) {
        return boxRepo.findByMemberId(memberId);
    }

    private EmailBox pickUnusedBox() {
        List<EmailBox> list = boxRepo.pickUnused(PageRequest.of(0, 1));
        if (list.isEmpty()) {
            throw new BizException("邮箱库存空了，先去邮箱库存页批量生成");
        }
        return list.get(0);
    }

    private SmsNumber pickNumber(int rentDays) {
        // 一次性套餐只配一次性号：把 36 元的物理卡搭进 19 元的单里，卖一单亏一单
        String type = rentDays > 0 ? "RENTAL" : "ONE_TIME";
        List<SmsNumber> list = numberRepo.pickAvailableByType(type, LocalDateTime.now(), PageRequest.of(0, 1));
        if (list.isEmpty()) {
            throw new BizException("RENTAL".equals(type)
                    ? "当前没有可用的长期租用号，请先在号码页租号"
                    : "当前没有可用的一次性号，请先在号码页拉号");
        }
        return list.get(0);
    }

    private Map<String, Object> bind(EmailBox box, SmsNumber number, MemberUser member, Long orderId) {
        if (!"UNUSED".equals(box.getStatus())) {
            throw new BizException("邮箱 " + box.getAddress() + " 不是可用状态（" + box.getStatus() + "）");
        }
        if (number != null && !"ACTIVE".equals(number.getStatus())) {
            throw new BizException("号码 " + number.getPhone() + " 不是可用状态（" + number.getStatus() + "）");
        }
        LocalDateTime now = LocalDateTime.now();
        box.setStatus("BOUND");
        box.setMemberId(member.getId());
        box.setMemberEmail(member.getEmail());
        box.setOrderId(orderId);
        box.setDeliveredAt(now);
        box.setBoundAt(now);
        if (number != null) {
            box.setSmsNumberId(number.getId());
            box.setPhone(number.getPhone());
        }
        boxRepo.save(box);

        if (number != null) {
            number.setEmailBoxId(box.getId());
            number.setMemberId(member.getId());
            number.setOrderId(orderId);
            numberRepo.save(number);
        }

        opLog.log("PROVISION", "email-box:" + box.getAddress(),
                "交付给 " + member.getEmail() + (number == null ? "（仅邮箱）" : "，号码 " + number.getPhone()));
        return credential(box, number);
    }

    /** 会员自助换号上限：一单最多换 2 次，防止无限薅号 */
    public static final int MAX_NUMBER_CHANGE = 2;

    /**
     * 会员自助换号：把当前绑定的号码退掉（能向上游退款就退、退不了也置失效不回流），
     * 再从号池取一个一次性号改绑到同一邮箱。邮箱、密码、订单都不动。
     *
     * 只允许一次性号换号：长期租用号是付了租期的，退了也不退款，必须走客服。
     */
    @Transactional
    public Map<String, Object> changeNumberForBox(Long boxId, Long memberId, String reason) {
        EmailBox box = boxRepo.findById(boxId).orElseThrow(() -> new BizException("凭据不存在"));
        if (!memberId.equals(box.getMemberId())) {
            throw new BizException("这不是你的凭据");
        }
        if (box.getSmsNumberId() == null) {
            throw new BizException("这个凭据没有绑定号码，不需要换号");
        }
        int used = box.getNumberChangeCount() == null ? 0 : box.getNumberChangeCount();
        if (used >= MAX_NUMBER_CHANGE) {
            throw new BizException("自助换号已用完（每单最多 " + MAX_NUMBER_CHANGE + " 次），请提交工单由客服处理");
        }
        SmsNumber old = numberRepo.findById(box.getSmsNumberId()).orElse(null);
        if (old != null && "RENTAL".equals(old.getType())) {
            throw new BizException("长期租用号不支持自助换号（租期已付费），请联系客服处理");
        }
        List<SmsNumber> cand = numberRepo.pickAvailableByType("ONE_TIME", LocalDateTime.now(), PageRequest.of(0, 1));
        if (cand.isEmpty()) {
            throw new BizException("号池暂无可用号码，已记录需求，请稍后重试或提交工单");
        }
        String oldPhone = old == null ? box.getPhone() : old.getPhone();
        if (old != null) {
            retireNumber(old, "会员自助换号（原号 " + oldPhone + "）");
        }
        SmsNumber fresh = cand.get(0);
        fresh.setEmailBoxId(box.getId());
        fresh.setMemberId(memberId);
        fresh.setOrderId(box.getOrderId());
        fresh.setStatus("ACTIVE");
        numberRepo.save(fresh);

        box.setSmsNumberId(fresh.getId());
        box.setPhone(fresh.getPhone());
        box.setNumberChangeCount(used + 1);
        boxRepo.save(box);

        opLog.log("CHANGE_NUMBER", "email-box:" + box.getAddress(),
                "换号 " + oldPhone + " → " + fresh.getPhone() + (reason == null || reason.isBlank() ? "" : "，原因：" + reason));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("emailBoxId", box.getId());
        res.put("email", box.getAddress());
        res.put("phone", fresh.getPhone());
        res.put("oldPhone", oldPhone);
        res.put("smsNumberId", fresh.getId());
        res.put("remainChange", MAX_NUMBER_CHANGE - used - 1);
        res.put("message", "已换号，请用新号码重新触发验证码");
        return res;
    }

    /**
     * 订单退款回收：把这一单交付出去的凭据全部作废，号码向上游退单尽量拿回钱。
     *
     * 关键判断：邮箱/账号已经给客户看过密码，绝不能回库存二次售卖（会串号），只能作废。
     */
    @Transactional
    public Map<String, Object> reclaimByOrder(Long orderId) {
        List<String> numbers = new java.util.ArrayList<>();
        List<String> boxes = new java.util.ArrayList<>();
        for (EmailBox box : boxRepo.findByOrderId(orderId)) {
            if (box.getSmsNumberId() != null) {
                numberRepo.findById(box.getSmsNumberId())
                        .ifPresent(n -> { retireNumber(n, "订单 #" + orderId + " 退款回收"); numbers.add(n.getPhone()); });
            }
            box.setSmsNumberId(null);
            box.setPhone(null);
            box.setStatus("REVOKED");
            box.setRemark("订单 #" + orderId + " 退款回收，作废不可复用");
            boxRepo.save(box);
            boxes.add(box.getAddress());
        }
        List<String> accounts = new java.util.ArrayList<>();
        for (AiAccount a : accountRepo.findByOrderId(orderId)) {
            a.setStatus("REVOKED");
            a.setRemark("订单 #" + orderId + " 退款回收，作废不可复用");
            accountRepo.save(a);
            accounts.add(a.getEmail());
        }
        if (!boxes.isEmpty() || !numbers.isEmpty() || !accounts.isEmpty()) {
            opLog.log("RECLAIM", "order:" + orderId,
                    "退款回收：邮箱 " + boxes + " 号码 " + numbers + " 账号 " + accounts);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("mailboxes", boxes);
        res.put("numbers", numbers);
        res.put("accounts", accounts);
        return res;
    }

    /**
     * 号码退役：一次性号还没收过码就向上游退单退钱；其余情况（已收码 / 租用号 / 上游异常）直接置失效。
     * 无论哪种都不改回 ACTIVE，避免把用过的号再卖一次。
     */
    private void retireNumber(SmsNumber n, String why) {
        boolean neverUsed = n.getCode() == null || n.getCode().isBlank();
        String status = "REVOKED";
        if ("ONE_TIME".equals(n.getType()) && neverUsed && n.getProviderOrderId() != null) {
            try {
                smsRegistry.get(n.getProvider()).cancel(n.getProviderOrderId());
                status = "CANCELLED";
            } catch (Exception e) {
                log.warn("上游退单失败 {}：{}", n.getPhone(), e.getMessage());
                n.setRemark("上游退单失败：" + e.getMessage());
            }
        }
        n.setStatus(status);
        n.setEmailBoxId(null);
        n.setMemberId(null);
        String old = n.getRemark() == null || n.getRemark().isBlank() ? "" : n.getRemark() + " / ";
        n.setRemark(old + why);
        numberRepo.save(n);
    }

    /** 凭据：明文密码只在这一个返回体里出现，前端只允许展示一次 */
    private Map<String, Object> credential(EmailBox box, SmsNumber number) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("emailBoxId", box.getId());
        m.put("email", box.getAddress());
        m.put("password", crypto.decrypt(box.getPasswordEnc()));
        m.put("phone", number == null ? null : number.getPhone());
        m.put("smsNumberId", number == null ? null : number.getId());
        m.put("numberType", number == null ? null : number.getType());
        m.put("numberExpireAt", number == null ? null : number.getExpireAt());
        m.put("secondVerify", number != null && "RENTAL".equals(number.getType()));
        m.put("deliveredAt", box.getDeliveredAt());
        return m;
    }
}
