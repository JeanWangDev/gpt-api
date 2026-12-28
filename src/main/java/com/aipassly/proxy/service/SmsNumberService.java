package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import com.aipassly.proxy.entity.SmsNumber;
import com.aipassly.proxy.repository.SmsNumberRepository;
import com.aipassly.proxy.service.sms.SmsOrder;
import com.aipassly.proxy.service.sms.SmsProviderAdapter;
import com.aipassly.proxy.service.sms.SmsProviderRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 号码库存：拉号（一次性 / 长期）、查码、取消退款、到期处理。
 *
 * 两条链路成本结构完全不同，别混：
 *  - 一次性：失败要立刻 cancel 把钱退回来，否则损耗率直接烧穿毛利；
 *  - 租用：买的是时间，到期不退款，所以要做到期前提醒和续租。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SmsNumberService {

    private final SmsNumberRepository repo;
    private final SmsProviderRegistry registry;
    private final OpLogService opLog;

    @Value("${app.sms.provider:MOCK}")
    private String defaultProvider;

    public Page<SmsNumber> page(String kw, String status, String type, String provider, int page, int size) {
        return repo.search(kw, status, type, provider, PageRequest.of(Math.max(page - 1, 0), size));
    }

    public SmsNumber get(Long id) {
        return repo.findById(id).orElseThrow(() -> new BizException("号码不存在"));
    }

    public List<String> providers() {
        return registry.providers();
    }

    /** 可用国家 + 报价：后台拉号时给下拉选项，选完再下单 */
    public Object catalog(String provider, String product) {
        SmsProviderAdapter adapter = registry.get(provider == null || provider.isBlank() ? defaultProvider : provider);
        try {
            return adapter.catalog(product);
        } catch (Exception e) {
            log.warn("查询 {} 可售国家失败：{}", adapter.provider(), e.getMessage());
            return List.of();
        }
    }

    /** 供应商账户状态：配没配 key、余额多少 */
    public Map<String, Object> profile(String provider) {
        SmsProviderAdapter adapter = registry.get(provider == null || provider.isBlank() ? defaultProvider : provider);
        try {
            return adapter.profile();
        } catch (Exception e) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("provider", adapter.provider());
            m.put("ready", false);
            m.put("note", "查询失败：" + e.getMessage());
            return m;
        }
    }

    /**
     * 批量拉一次性号。
     * 单个失败不打断整批：失败的记一条 FAILED 便于看供应商成功率。
     */
    @Transactional
    public Map<String, Object> pullOnce(String provider, String product, String country, String operator, int count) {
        if (count <= 0 || count > 50) {
            throw new BizException("单次拉号数量需在 1–50 之间");
        }
        SmsProviderAdapter adapter = registry.get(provider == null || provider.isBlank() ? defaultProvider : provider);
        int ok = 0;
        List<String> errors = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            try {
                SmsOrder order = adapter.buyOnce(product, country, operator);
                repo.save(toEntity(order, adapter.provider(), "ONE_TIME", country, product));
                ok++;
            } catch (Exception e) {
                log.warn("拉一次性号失败：{}", e.getMessage());
                errors.add(e.getMessage());
                SmsNumber failed = new SmsNumber();
                failed.setType("ONE_TIME");
                failed.setProvider(adapter.provider());
                failed.setPhone("-");
                failed.setCountry(country);
                failed.setProduct(product);
                failed.setStatus("FAILED");
                failed.setRemark(e.getMessage());
                repo.save(failed);
            }
        }
        opLog.log("PULL", "sms-number", "一次性拉号 " + ok + "/" + count + "（" + adapter.provider() + " / " + product + "）");
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", ok);
        res.put("failed", count - ok);
        res.put("errors", errors);
        return res;
    }

    /** 批量租用长期号（物理卡/私有号） */
    @Transactional
    public Map<String, Object> rent(String provider, String product, String country, String operator, int days, int count) {
        if (count <= 0 || count > 20) {
            throw new BizException("单次租号数量需在 1–20 之间");
        }
        if (days <= 0) {
            throw new BizException("租用天数必须大于 0");
        }
        SmsProviderAdapter adapter = registry.get(provider == null || provider.isBlank() ? defaultProvider : provider);
        int ok = 0;
        List<String> errors = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            try {
                SmsOrder order = adapter.rent(product, country, days);
                SmsNumber saved = toEntity(order, adapter.provider(), "RENTAL", country, product);
                saved.setRentDays(days);
                repo.save(saved);
                ok++;
            } catch (Exception e) {
                log.warn("租号失败：{}", e.getMessage());
                errors.add(e.getMessage());
            }
        }
        opLog.log("RENT", "sms-number", "租用号码 " + ok + "/" + count + "（" + days + " 天）");
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", ok);
        res.put("failed", count - ok);
        res.put("errors", errors);
        return res;
    }

    /**
     * 查码：命中就落库并把状态打到 CODE_RECEIVED。
     * 前端用轮询调这个接口即可，不要长连接，接码平台的响应本来就不稳定。
     */
    @Transactional
    public Map<String, Object> poll(Long id) {
        SmsNumber n = get(id);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", n.getId());
        res.put("phone", n.getPhone());
        if ("CANCELLED".equals(n.getStatus()) || "EXPIRED".equals(n.getStatus())) {
            res.put("code", null);
            res.put("status", n.getStatus());
            res.put("message", "号码已失效，请换号");
            return res;
        }
        if (n.getCode() != null && !n.getCode().isBlank()) {
            res.put("code", n.getCode());
            res.put("status", n.getStatus());
            res.put("message", "ok（缓存）");
            return res;
        }
        SmsProviderAdapter adapter = registry.get(n.getProvider());
        String code = adapter.pollCode(n.getProviderOrderId());
        if (code == null) {
            res.put("code", null);
            res.put("status", n.getStatus());
            res.put("message", "等待短信中，稍后再试");
            return res;
        }
        n.setCode(code);
        n.setCodeAt(LocalDateTime.now());
        n.setStatus("CODE_RECEIVED");
        repo.save(n);
        opLog.log("POLL_CODE", "sms-number:" + n.getPhone(), "收到验证码");
        res.put("code", code);
        res.put("status", n.getStatus());
        res.put("message", "ok");
        return res;
    }

    /** 取消并退款：一次性号收不到码必须走这里，否则钱白烧 */
    @Transactional
    public SmsNumber cancel(Long id) {
        SmsNumber n = get(id);
        if ("CANCELLED".equals(n.getStatus())) {
            return n;
        }
        if ("RENTAL".equals(n.getType())) {
            throw new BizException("租用号到期不退款，取消会白付租金；如果只是不想用，请直接置为失效");
        }
        registry.get(n.getProvider()).cancel(n.getProviderOrderId());
        n.setStatus("CANCELLED");
        repo.save(n);
        opLog.log("CANCEL", "sms-number:" + n.getPhone(), "取消订单并申请退款");
        return n;
    }

    /**
     * 续租同一个号码：在原到期时间上往后推 days 天。
     *
     * 三条硬规则：
     *  1) 只有 RENTAL 能续，一次性号续了也没用（收过一次码就废）；
     *  2) 必须没到期。过期号已经被供应商回收进公共池，续不了，只能换新号；
     *  3) 供应商必须返回同一个号码。返回新号说明它只是重新下单，要抛错让人工换号，
     *     不能偷偷把会员的绑定改掉。
     */
    @Transactional
    public SmsNumber renew(Long id, int days) {
        SmsNumber n = get(id);
        if (!"RENTAL".equals(n.getType())) {
            throw new BizException("一次性号不能续租，到期请重新拉号");
        }
        if (days <= 0 || days > 365) {
            throw new BizException("续租天数需在 1–365 之间");
        }
        if ("EXPIRED".equals(n.getStatus()) || "CANCELLED".equals(n.getStatus())) {
            throw new BizException("号码已失效或已取消，供应商那边已回收，续不回来，请换号");
        }
        if (n.getExpireAt() != null && n.getExpireAt().isBefore(LocalDateTime.now())) {
            throw new BizException("号码已过期，供应商已回收，请换号（换号后原邮箱绑定会自动迁移）");
        }

        SmsProviderAdapter adapter = registry.get(n.getProvider());
        SmsOrder order = adapter.renew(n.getProviderOrderId(), days);
        if (order.phone() != null && !order.phone().isBlank() && !order.phone().equals(n.getPhone())) {
            throw new BizException("供应商返回了另一个号码（" + order.phone()
                    + "），说明它不支持续租同一号，请走换号流程");
        }

        BigDecimal add = order.cost() == null ? BigDecimal.ZERO : order.cost();
        n.setExpireAt(order.expireAt() == null
                ? (n.getExpireAt() == null ? LocalDateTime.now() : n.getExpireAt()).plusDays(days)
                : order.expireAt());
        n.setRentDays((n.getRentDays() == null ? 0 : n.getRentDays()) + days);
        n.setRenewCount((n.getRenewCount() == null ? 0 : n.getRenewCount()) + 1);
        n.setTotalCost((n.getTotalCost() == null ? BigDecimal.ZERO : n.getTotalCost()).add(add));
        n.setRenewedAt(LocalDateTime.now());
        if ("EXPIRED".equals(n.getStatus())) {
            n.setStatus("ACTIVE");
        }
        repo.save(n);
        opLog.log("RENEW", "sms-number:" + n.getPhone(),
                "续租 " + days + " 天，第 " + n.getRenewCount() + " 次，累计成本 " + n.getTotalCost());
        return n;
    }

    /**
     * 即将到期的租用号。前端拿来做"续租还是换号"的提醒条。
     * 这是唯一能救回号码的窗口：过期之后号就回供应商池了。
     */
    public List<SmsNumber> expiring(int days) {
        LocalDateTime now = LocalDateTime.now();
        return repo.findExpiring(now, now.plusDays(Math.max(days, 1)));
    }

    @Transactional
    public void delete(Long id) {
        SmsNumber n = get(id);
        if ("ACTIVE".equals(n.getStatus()) || "PENDING".equals(n.getStatus())) {
            throw new BizException("号码还在有效期内，先取消或置失效再删");
        }
        repo.delete(n);
        opLog.log("DELETE", "sms-number:" + n.getPhone(), "删除号码记录");
    }

    public Map<String, Object> summary() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("provider", defaultProvider);
        m.put("total", repo.count());
        m.put("active", repo.countByStatus("ACTIVE"));
        m.put("activeOneTime", repo.countByTypeAndStatus("ONE_TIME", "ACTIVE"));
        m.put("activeRental", repo.countByTypeAndStatus("RENTAL", "ACTIVE"));
        m.put("codeReceived", repo.countByStatus("CODE_RECEIVED"));
        m.put("expired", repo.countByStatus("EXPIRED") + repo.countByStatus("CANCELLED"));
        m.put("failed", repo.countByStatus("FAILED"));
        return m;
    }

    private SmsNumber toEntity(SmsOrder order, String provider, String type, String country, String product) {
        SmsNumber n = new SmsNumber();
        n.setType(type);
        n.setProvider(provider);
        n.setProviderOrderId(order.providerOrderId());
        n.setPhone(order.phone());
        n.setCountry(country);
        n.setProduct(product);
        n.setStatus("ACTIVE");
        BigDecimal cost = order.cost() == null ? BigDecimal.ZERO : order.cost();
        n.setCost(cost);
        n.setTotalCost(cost);
        n.setExpireAt(order.expireAt());
        return n;
    }
}
