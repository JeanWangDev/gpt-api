package com.aipassly.proxy.service;

import com.aipassly.proxy.entity.EmailBox;
import com.aipassly.proxy.entity.EmailDomain;
import com.aipassly.proxy.entity.Order;
import com.aipassly.proxy.entity.SmsNumber;
import com.aipassly.proxy.repository.AiAccountRepository;
import com.aipassly.proxy.repository.EmailBoxRepository;
import com.aipassly.proxy.repository.EmailDomainRepository;
import com.aipassly.proxy.repository.MemberUserRepository;
import com.aipassly.proxy.repository.OrderRepository;
import com.aipassly.proxy.repository.PlanRepository;
import com.aipassly.proxy.repository.SmsNumberRepository;
import com.aipassly.proxy.repository.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 看板统计。中转砍掉后口径换成"库存 + 交付 + 交易"：
 * 这个生意真正要盯的是 可用邮箱、可用号码、今日交付、号成本。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StatsService {

    private final MemberUserRepository memberRepo;
    private final AiAccountRepository accountRepo;
    private final OrderRepository orderRepo;
    private final PlanRepository planRepo;
    private final SubscriptionRepository subRepo;
    private final EmailBoxRepository boxRepo;
    private final EmailDomainRepository domainRepo;
    private final SmsNumberRepository numberRepo;

    /**
     * 概览是 30 多次 count/sum 查询，TiDB 云端库每次往返约 0.8s，现算要 25–30 秒。
     * 后台每 20 秒预热一次，接口直接读缓存（首屏 <50ms）。
     * 刚启动、缓存还没热时先同步算一次，避免前端拿到空数据。
     */
    private volatile Map<String, Object> overviewCache;

    @Scheduled(fixedRate = 20000, initialDelay = 3000)
    public void refreshOverviewCache() {
        try {
            this.overviewCache = computeOverview();
        } catch (Exception e) {
            log.warn("刷新概览缓存失败：{}", e.getMessage());
        }
    }

    public Map<String, Object> overview() {
        Map<String, Object> c = overviewCache;
        return c != null ? c : computeOverview();
    }

    private Map<String, Object> computeOverview() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        LocalDateTime todayEnd = todayStart.plusDays(1);
        LocalDateTime monthStart = LocalDate.now().withDayOfMonth(1).atStartOfDay();

        Map<String, Object> m = new LinkedHashMap<>();

        // 会员
        m.put("totalMembers", memberRepo.count());
        m.put("activeMembers", memberRepo.countByStatus("ACTIVE"));
        m.put("newMembersToday", memberRepo.countByCreatedAtAfter(todayStart));
        m.put("memberBalance", memberRepo.sumBalance());
        m.put("expiringMembers", memberRepo.countByExpireAtBetween(LocalDateTime.now(), LocalDateTime.now().plusDays(7)));

        // 交易
        m.put("todayOrders", orderRepo.countByCreatedAtAfter(todayStart));
        m.put("todayRevenue", orderRepo.sumPaidBetween(todayStart, todayEnd));
        m.put("monthRevenue", orderRepo.sumPaidBetween(monthStart, todayEnd));
        m.put("totalRevenue", orderRepo.sumPaidAmount());
        m.put("pendingOrders", orderRepo.countByStatus("PENDING"));

        // 邮箱库存
        long boxTotal = boxRepo.count();
        long boxUnused = boxRepo.countByStatus("UNUSED");
        m.put("emailTotal", boxTotal);
        m.put("emailUnused", boxUnused);
        m.put("emailDelivered", boxRepo.countByStatus("DELIVERED") + boxRepo.countByStatus("BOUND"));
        m.put("emailTodayGenerated", boxRepo.countByCreatedAtAfter(todayStart));
        m.put("domains", domainRepo.count());
        m.put("activeDomains", domainRepo.countByStatus("ACTIVE"));
        m.put("emailAvailableRate", boxTotal == 0 ? 0 :
                BigDecimal.valueOf(boxUnused * 100.0 / boxTotal).setScale(1, RoundingMode.HALF_UP));

        // 号码库存
        long activeNumbers = numberRepo.countByStatus("ACTIVE");
        long activeRental = numberRepo.countByTypeAndStatus("RENTAL", "ACTIVE");
        m.put("smsTotal", numberRepo.count());
        m.put("smsActive", activeNumbers);
        m.put("smsActiveRental", activeRental);
        m.put("smsActiveOneTime", numberRepo.countByTypeAndStatus("ONE_TIME", "ACTIVE"));
        m.put("smsFailed", numberRepo.countByStatus("FAILED"));
        m.put("smsExpired", numberRepo.countByStatus("EXPIRED") + numberRepo.countByStatus("CANCELLED"));

        // 交付与成本
        m.put("todayDelivered", boxRepo.countByMemberIdIsNotNullAndDeliveredAtAfter(todayStart));
        m.put("totalDelivered", boxRepo.countByStatus("BOUND") + boxRepo.countByStatus("DELIVERED"));
        m.put("smsCostTotal", numberRepo.sumCost());
        m.put("smsCostToday", numberRepo.sumCostBetween(todayStart, todayEnd));

        // 成品账号（第二期并入凭据包，这里先保留口径）
        long totalAccounts = accountRepo.count();
        m.put("totalAccounts", totalAccounts);
        m.put("availableAccounts", accountRepo.countByStatus("AVAILABLE"));
        m.put("inUseAccounts", accountRepo.countByStatus("IN_USE"));

        m.put("totalPlans", planRepo.count());
        m.put("activeSubscriptions", subRepo.countByStatus("ACTIVE"));
        return m;
    }

    /** 最近 N 天：营收 / 交付 / 新增会员 */
    public List<Map<String, Object>> trend(int days) {
        int d = Math.min(Math.max(days, 7), 90);
        LocalDate from = LocalDate.now().minusDays(d - 1L);
        LocalDateTime fromTime = from.atStartOfDay();

        Map<String, BigDecimal> revenueMap = new HashMap<>();
        for (Order o : orderRepo.findByStatusAndPaidAtBetween("PAID", fromTime, LocalDateTime.now().plusDays(1))) {
            revenueMap.merge(o.getPaidAt().toLocalDate().toString(), o.getAmount(), BigDecimal::add);
        }

        Map<String, Long> deliveredMap = new HashMap<>();
        for (EmailBox b : boxRepo.findAll()) {
            if (b.getDeliveredAt() != null && !b.getDeliveredAt().isBefore(fromTime)) {
                deliveredMap.merge(b.getDeliveredAt().toLocalDate().toString(), 1L, Long::sum);
            }
        }

        Map<String, Long> memberMap = new HashMap<>();
        memberRepo.findAll().forEach(u -> {
            if (u.getCreatedAt() != null && !u.getCreatedAt().isBefore(fromTime)) {
                memberMap.merge(u.getCreatedAt().toLocalDate().toString(), 1L, Long::sum);
            }
        });

        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = 0; i < d; i++) {
            String key = from.plusDays(i).toString();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", key.substring(5)); // MM-dd
            row.put("revenue", revenueMap.getOrDefault(key, BigDecimal.ZERO));
            row.put("delivered", deliveredMap.getOrDefault(key, 0L));
            row.put("newMembers", memberMap.getOrDefault(key, 0L));
            result.add(row);
        }
        return result;
    }

    /** 套餐销量 Top：卖得动的是哪一档 */
    public List<Map<String, Object>> planRank(int days) {
        LocalDateTime from = LocalDate.now().minusDays(days - 1L).atStartOfDay();
        Map<String, long[]> map = new HashMap<>();
        for (Order o : orderRepo.findByCreatedAtAfter(from)) {
            if (!"PAID".equals(o.getStatus())) {
                continue;
            }
            String key = o.getPlanName() == null ? "未命名套餐" : o.getPlanName();
            long[] arr = map.computeIfAbsent(key, k -> new long[2]);
            arr[0] += 1;
            arr[1] += o.getAmount() == null ? 0 : o.getAmount().longValue();
        }
        return map.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue()[1], a.getValue()[1]))
                .limit(8)
                .map(e -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("plan", e.getKey());
                    row.put("orders", e.getValue()[0]);
                    row.put("amount", e.getValue()[1]);
                    return row;
                })
                .toList();
    }

    /** 域名负荷：谁今天快打满了，提前加域名 */
    public List<Map<String, Object>> domainLoad() {
        return domainRepo.findAll().stream()
                .sorted((a, b) -> Integer.compare(pct(b), pct(a)))
                .limit(6)
                .map(d -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("domain", d.getDomain());
                    row.put("todayCount", d.getTodayCount());
                    row.put("dailyLimit", d.getDailyLimit());
                    row.put("percent", pct(d));
                    row.put("status", d.getStatus());
                    return row;
                })
                .toList();
    }

    /** 号码供给健康度：库存还剩多少能用 */
    public List<Map<String, Object>> numberSupply() {
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(row("一次性可用", numberRepo.countByTypeAndStatus("ONE_TIME", "ACTIVE")));
        list.add(row("租用可用", numberRepo.countByTypeAndStatus("RENTAL", "ACTIVE")));
        list.add(row("已收码", numberRepo.countByStatus("CODE_RECEIVED")));
        list.add(row("失败", numberRepo.countByStatus("FAILED")));
        list.add(row("过期/取消", numberRepo.countByStatus("EXPIRED") + numberRepo.countByStatus("CANCELLED")));
        return list;
    }

    private Map<String, Object> row(String name, long value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("value", value);
        return m;
    }

    private int pct(EmailDomain d) {
        int limit = d.getDailyLimit() == null || d.getDailyLimit() == 0 ? 1 : d.getDailyLimit();
        int used = d.getTodayCount() == null ? 0 : d.getTodayCount();
        return (int) Math.round(used * 100.0 / limit);
    }

    /** 未使用的号码成本占用（钱压在库存里的量） */
    @SuppressWarnings("unused")
    private BigDecimal idleCost() {
        List<SmsNumber> list = numberRepo.pickAvailable(LocalDateTime.now(),
                org.springframework.data.domain.PageRequest.of(0, 1000));
        return list.stream().map(n -> n.getCost() == null ? BigDecimal.ZERO : n.getCost())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
