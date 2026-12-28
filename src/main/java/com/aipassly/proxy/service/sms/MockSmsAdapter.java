package com.aipassly.proxy.service.sms;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 假号供应商：不花钱、不联网，用于把"下单 → 分配 → 取码 → 过期回收"整条链路跑通。
 * 拿到真 key 之前，用它做联调和演示；上线前把 app.sms.provider 改成 FIVESIM / GOTSMS。
 */
@Component
public class MockSmsAdapter implements SmsProviderAdapter {

    /** providerOrderId -> 已轮询次数，用于模拟"第二次查码才返回验证码" */
    private final Map<String, AtomicInteger> polls = new ConcurrentHashMap<>();

    @Override
    public String provider() {
        return "MOCK";
    }

    @Override
    public SmsOrder buyOnce(String product, String country, String operator) {
        String id = "MOCK-" + UUID.randomUUID().toString().substring(0, 8);
        polls.put(id, new AtomicInteger());
        String phone = "+1202555" + String.format("%04d", (int) (Math.random() * 10000));
        // 一次性号 15 分钟后失效，和真实供应商的窗口接近
        return new SmsOrder(id, phone, new BigDecimal("0.50"), LocalDateTime.now().plusMinutes(15));
    }

    @Override
    public SmsOrder rent(String product, String country, int days) {
        String id = "MOCK-R-" + UUID.randomUUID().toString().substring(0, 8);
        polls.put(id, new AtomicInteger());
        String phone = "+1415555" + String.format("%04d", (int) (Math.random() * 10000));
        return new SmsOrder(id, phone, new BigDecimal("0.50").multiply(BigDecimal.valueOf(days)),
                LocalDateTime.now().plusDays(Math.max(days, 1)));
    }

    @Override
    public String pollCode(String providerOrderId) {
        AtomicInteger c = polls.computeIfAbsent(providerOrderId, k -> new AtomicInteger());
        // 第一次查码返回空，模拟真实等待；第二次开始给固定验证码，便于测试
        return c.incrementAndGet() < 2 ? null : "888888";
    }

    @Override
    public void cancel(String providerOrderId) {
        polls.remove(providerOrderId);
    }

    /** 续租：号码不变。到期时间传 null，由业务层在原到期时间上累加（这也是真实供应商缺 end_time 时的兜底口径） */
    @Override
    public SmsOrder renew(String providerOrderId, int extraDays) {
        return new SmsOrder(providerOrderId, null,
                new BigDecimal("0.50").multiply(BigDecimal.valueOf(extraDays)), null);
    }

    /** 假目录：让后台的国家下拉在没 key 时也能演示，价格是编的，别拿它定价 */
    @Override
    public List<SmsCountryOffer> catalog(String product) {
        return List.of(
                new SmsCountryOffer("indonesia", "印尼", new BigDecimal("12.00"), new BigDecimal("1.10"), 320),
                new SmsCountryOffer("vietnam", "越南", new BigDecimal("14.00"), new BigDecimal("1.30"), 210),
                new SmsCountryOffer("philippines", "菲律宾", new BigDecimal("16.00"), new BigDecimal("1.50"), 150),
                new SmsCountryOffer("russia", "俄罗斯", new BigDecimal("19.00"), new BigDecimal("1.80"), 90),
                new SmsCountryOffer("england", "英国", new BigDecimal("28.00"), new BigDecimal("2.60"), 40),
                new SmsCountryOffer("usa", "美国", new BigDecimal("35.00"), new BigDecimal("3.20"), 25));
    }

    @Override
    public Map<String, Object> profile() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("provider", provider());
        m.put("ready", true);
        m.put("balance", new BigDecimal("100.00"));
        m.put("note", "当前是 Mock 供应商，不产生真实费用；要真号请把 app.sms.provider 改成 FIVESIM 并填 key");
        return m;
    }
}
