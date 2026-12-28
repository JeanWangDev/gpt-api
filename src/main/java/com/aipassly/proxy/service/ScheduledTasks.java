package com.aipassly.proxy.service;

import com.aipassly.proxy.entity.AiAccount;
import com.aipassly.proxy.entity.EmailBox;
import com.aipassly.proxy.entity.EmailDomain;
import com.aipassly.proxy.entity.SmsNumber;
import com.aipassly.proxy.entity.Subscription;
import com.aipassly.proxy.repository.AiAccountRepository;
import com.aipassly.proxy.repository.EmailBoxRepository;
import com.aipassly.proxy.repository.EmailDomainRepository;
import com.aipassly.proxy.repository.SmsNumberRepository;
import com.aipassly.proxy.repository.SubscriptionRepository;
import com.aipassly.proxy.service.sms.SmsProviderRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 定时任务，全部围绕"别让成本白烧"来设计：
 *  1) 一次性号超时未收码 → 立刻 cancel 退款（这一步省的就是毛利）；
 *  2) 租用号到期 → 置失效并解绑邮箱，避免会员拿着废号去登录；
 *  3) 账号 / 订阅过期置位；
 *  4) 每天 0 点清零域名当日开号量、账号当日调用量。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduledTasks {

    private final AiAccountRepository accountRepo;
    private final SubscriptionRepository subRepo;
    private final SmsNumberRepository numberRepo;
    private final EmailBoxRepository boxRepo;
    private final EmailDomainRepository domainRepo;
    private final SmsProviderRegistry providers;

    /** 每 5 分钟：一次性号超时退款 + 租用号到期失效 */
    @Scheduled(cron = "0 */5 * * * ?")
    @Transactional
    public void expireNumbers() {
        LocalDateTime now = LocalDateTime.now();

        List<SmsNumber> timeouts = numberRepo.findTimeoutOneTime(now);
        int refunded = 0;
        for (SmsNumber n : timeouts) {
            try {
                providers.get(n.getProvider()).cancel(n.getProviderOrderId());
                n.setStatus("CANCELLED");
                n.setRemark("超时未收码，已取消退款");
                refunded++;
            } catch (Exception e) {
                n.setStatus("EXPIRED");
                n.setRemark("超时且取消失败：" + e.getMessage());
                log.warn("一次性号 {} 取消失败：{}", n.getPhone(), e.getMessage());
            }
        }
        if (!timeouts.isEmpty()) {
            numberRepo.saveAll(timeouts);
            log.info("一次性号超时处理 {} 条（退款 {} 条）", timeouts.size(), refunded);
        }

        List<SmsNumber> rentals = numberRepo.findExpiredRental(now);
        for (SmsNumber n : rentals) {
            n.setStatus("EXPIRED");
            n.setRemark("租用到期");
            // 解绑邮箱，让前台明确提示"需要续租/换号"，而不是让会员拿着废号反复试
            if (n.getEmailBoxId() != null) {
                boxRepo.findById(n.getEmailBoxId()).ifPresent(box -> {
                    if ("BOUND".equals(box.getStatus())) {
                        box.setStatus("DELIVERED");
                        box.setSmsNumberId(null);
                        box.setPhone(null);
                        box.setRemark("号码到期，等待续租或换号");
                        boxRepo.save(box);
                    }
                });
            }
        }
        if (!rentals.isEmpty()) {
            numberRepo.saveAll(rentals);
            log.info("租用号到期处理 {} 条", rentals.size());
        }
    }

    /** 每 10 分钟：账号 / 订阅过期 */
    @Scheduled(cron = "0 */10 * * * ?")
    @Transactional
    public void expireAccounts() {
        LocalDateTime now = LocalDateTime.now();

        List<Subscription> subs = subRepo.findByStatusAndEndAtBefore("ACTIVE", now);
        for (Subscription s : subs) {
            s.setStatus("EXPIRED");
        }
        if (!subs.isEmpty()) {
            subRepo.saveAll(subs);
            log.info("订阅过期处理 {} 条", subs.size());
        }

        List<AiAccount> accounts = accountRepo.findAll();
        int changed = 0;
        for (AiAccount a : accounts) {
            if (a.getExpireAt() != null && a.getExpireAt().isBefore(now)
                    && !"EXPIRED".equals(a.getStatus()) && !"DISABLED".equals(a.getStatus())) {
                a.setStatus("EXPIRED");
                a.setHealthScore(0);
                a.setLastCheckMsg("已过期，自动置为不可用");
                changed++;
            }
        }
        if (changed > 0) {
            accountRepo.saveAll(accounts);
            log.info("账号过期处理 {} 条", changed);
        }
    }

    /** 每天 0 点：域名当日开号量、账号当日调用量清零 */
    @Scheduled(cron = "0 0 0 * * ?")
    @Transactional
    public void resetDaily() {
        List<EmailDomain> domains = domainRepo.findAll();
        for (EmailDomain d : domains) {
            d.setTodayCount(0);
        }
        domainRepo.saveAll(domains);

        List<AiAccount> all = accountRepo.findAll();
        for (AiAccount a : all) {
            a.setTodayCalls(0L);
        }
        accountRepo.saveAll(all);
        log.info("已重置域名开号量与账号调用量");
    }

    /** 每天 3 点：交付超过 30 天的邮箱标记过期（保留期到了） */
    @Scheduled(cron = "0 0 3 * * ?")
    @Transactional
    public void expireDeliveredBoxes() {
        List<EmailBox> boxes = boxRepo.findDeliveredBefore(LocalDateTime.now().minusDays(30));
        for (EmailBox b : boxes) {
            b.setStatus("EXPIRED");
            b.setRemark("交付满 30 天，自动过期");
        }
        if (!boxes.isEmpty()) {
            boxRepo.saveAll(boxes);
            log.info("邮箱保留期到期处理 {} 条", boxes.size());
        }
    }
}
