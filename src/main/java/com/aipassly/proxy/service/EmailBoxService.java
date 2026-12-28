package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import com.aipassly.proxy.common.CryptoUtil;
import com.aipassly.proxy.entity.EmailBox;
import com.aipassly.proxy.entity.EmailDomain;
import com.aipassly.proxy.repository.EmailBoxRepository;
import com.aipassly.proxy.repository.EmailDomainRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 邮箱库存：域名管理 + 地址生成 + 取验证码。
 *
 * 生成规则（重要，直接决定损耗率）：
 *  - 每个域名每天有开号上限，超了就换域名，避免整域名被打成"一次性邮箱域名"；
 *  - 处于预热期（warmupDays > 0）的域名，实际限额减半；
 *  - 地址前缀随机 10 位 + 独立密码，禁止可预测（pool001 这种前缀必被批量关联）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailBoxService {

    private static final String ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789";
    private static final String PWD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789@#%";
    private static final SecureRandom RND = new SecureRandom();

    private final EmailDomainRepository domainRepo;
    private final EmailBoxRepository boxRepo;
    private final CryptoUtil crypto;
    private final OpLogService opLog;
    private final MailCodeReader mailCodeReader;

    /* ---------------- 域名 ---------------- */

    public List<EmailDomain> domains(String kw, String status) {
        return domainRepo.search(kw, status);
    }

    @Transactional
    public EmailDomain saveDomain(EmailDomain req) {
        if (req.getDomain() == null || req.getDomain().isBlank()) {
            throw new BizException("域名不能为空");
        }
        String d = req.getDomain().trim().toLowerCase();
        EmailDomain target;
        if (req.getId() != null) {
            target = domainRepo.findById(req.getId()).orElseThrow(() -> new BizException("域名不存在"));
        } else {
            if (domainRepo.existsByDomain(d)) {
                throw new BizException("域名已存在：" + d);
            }
            target = new EmailDomain();
        }
        target.setDomain(d);
        if (req.getStatus() != null) {
            target.setStatus(req.getStatus());
        }
        if (req.getDailyLimit() != null) {
            target.setDailyLimit(req.getDailyLimit());
        }
        if (req.getWarmupDays() != null) {
            target.setWarmupDays(req.getWarmupDays());
        }
        if (req.getSpfOk() != null) {
            target.setSpfOk(req.getSpfOk());
        }
        if (req.getDkimOk() != null) {
            target.setDkimOk(req.getDkimOk());
        }
        if (req.getRemark() != null) {
            target.setRemark(req.getRemark());
        }
        EmailDomain saved = domainRepo.save(target);
        opLog.log("SAVE", "email-domain:" + saved.getDomain(), "保存域名配置");
        return saved;
    }

    @Transactional
    public void deleteDomain(Long id) {
        EmailDomain d = domainRepo.findById(id).orElseThrow(() -> new BizException("域名不存在"));
        long used = boxRepo.countByDomainIdAndStatus(id, "UNUSED");
        if (used > 0) {
            throw new BizException("该域名下还有 " + used + " 个未售出的邮箱，先清空再删");
        }
        domainRepo.delete(d);
        opLog.log("DELETE", "email-domain:" + d.getDomain(), "删除域名");
    }

    /* ---------------- 地址 ---------------- */

    public Page<EmailBox> page(String kw, String status, Long domainId, int page, int size) {
        return boxRepo.search(kw, status, domainId, PageRequest.of(Math.max(page - 1, 0), size));
    }

    /**
     * 批量生成邮箱地址。
     *
     * @param domainId 指定域名，传 null 则按当日余量自动挑
     * @param count    生成数量
     */
    @Transactional
    public int generate(Long domainId, int count) {
        if (count <= 0 || count > 500) {
            throw new BizException("单次生成数量需在 1–500 之间");
        }
        List<EmailBox> batch = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            EmailDomain domain = domainId == null ? pickDomain() : checkQuota(domainId);
            EmailBox box = new EmailBox();
            String address = randomPrefix(10) + "@" + domain.getDomain();
            while (boxRepo.existsByAddress(address)) {
                address = randomPrefix(10) + "@" + domain.getDomain();
            }
            box.setAddress(address);
            box.setPasswordEnc(crypto.encrypt(randomPassword(12)));
            box.setDomainId(domain.getId());
            box.setDomain(domain.getDomain());
            box.setStatus("UNUSED");
            batch.add(box);

            domain.setTodayCount(domain.getTodayCount() + 1);
            domainRepo.save(domain);
        }
        boxRepo.saveAll(batch);
        opLog.log("GENERATE", "email-box", "生成邮箱 " + batch.size() + " 个");
        return batch.size();
    }

    /**
     * 批量导入外部成品邮箱（Outlook / Gmail / 自购邮箱）。
     *
     * 每行一个，支持 `邮箱,密码`、`邮箱 密码`、`邮箱----密码` 三种写法。
     * 这类邮箱不在我们的 catch-all 域名下，所以：
     *  - 域名表里自动登记一条 PAUSED 记录（只用于归类，不会拿来批量生成地址）；
     *  - 取码走不了公共 IMAP，会员端会提示"自行登录邮箱查看"，密码照样加密托管。
     */
    @Transactional
    public Map<String, Object> importBoxes(String text) {
        if (text == null || text.isBlank()) {
            throw new BizException("没有可导入的内容");
        }
        String[] lines = text.split("\r?\n");
        int imported = 0;
        int skipped = 0;
        int invalid = 0;
        List<String> bad = new ArrayList<>();
        List<EmailBox> batch = new ArrayList<>();

        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("[,;\\t]|\\s{2,}|----|\\|");
            String address = parts.length > 0 ? parts[0].trim() : "";
            String pwd = parts.length > 1 ? parts[1].trim() : "";
            if (!address.matches("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")) {
                // 兜底：只有空格分隔时按最后一个空格切
                int sp = line.lastIndexOf(' ');
                if (sp > 0) {
                    String a = line.substring(0, sp).trim();
                    if (a.matches("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")) {
                        address = a;
                        pwd = line.substring(sp + 1).trim();
                    }
                }
            }
            if (!address.matches("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")) {
                invalid++;
                if (bad.size() < 5) {
                    bad.add(line.length() > 40 ? line.substring(0, 40) + "…" : line);
                }
                continue;
            }
            if (boxRepo.existsByAddress(address)) {
                skipped++;
                continue;
            }
            String domainName = address.substring(address.indexOf('@') + 1).toLowerCase();
            EmailDomain domain = domainRepo.findAll().stream()
                    .filter(d -> domainName.equalsIgnoreCase(d.getDomain()))
                    .findFirst()
                    .orElseGet(() -> {
                        EmailDomain d = new EmailDomain();
                        d.setDomain(domainName);
                        d.setStatus("PAUSED");
                        d.setDailyLimit(0);
                        d.setWarmupDays(0);
                        d.setSpfOk(false);
                        d.setDkimOk(false);
                        d.setRemark("外部邮箱导入（" + domainName + "），不参与批量生成，只作归类");
                        return domainRepo.save(d);
                    });

            EmailBox box = new EmailBox();
            box.setAddress(address);
            box.setPasswordEnc(crypto.encrypt(pwd.isBlank() ? randomPassword(12) : pwd));
            box.setDomainId(domain.getId());
            box.setDomain(domain.getDomain());
            box.setStatus("UNUSED");
            box.setRemark("IMPORT · 外部邮箱（自带密码，取码需自行登录邮箱）");
            batch.add(box);
            imported++;
        }

        if (!batch.isEmpty()) {
            boxRepo.saveAll(batch);
            opLog.log("IMPORT", "email-box", "批量导入外部邮箱 " + imported + " 个");
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("imported", imported);
        res.put("skipped", skipped);
        res.put("invalid", invalid);
        res.put("samples", bad);
        res.put("notice", "外部邮箱（Outlook 等）没有公共 IMAP，系统无法自动抽验证码，交付后由会员登录邮箱自行查看；自有域名邮箱才支持一键取码。");
        return res;
    }

    /** 自动挑域名：优先没预热完以外的、当日用得最少的 */
    private EmailDomain pickDomain() {
        List<EmailDomain> list = domainRepo.pickable();
        if (list.isEmpty()) {
            throw new BizException("没有可用的邮箱域名，先去域名管理里加一个并确认 MX/SPF/DKIM");
        }
        return list.get(0);
    }

    private EmailDomain checkQuota(Long domainId) {
        EmailDomain d = domainRepo.findById(domainId).orElseThrow(() -> new BizException("域名不存在"));
        if (!"ACTIVE".equals(d.getStatus())) {
            throw new BizException("域名 " + d.getDomain() + " 当前不可用（" + d.getStatus() + "）");
        }
        int limit = d.getDailyLimit() == null ? 0 : d.getDailyLimit();
        if (d.getWarmupDays() != null && d.getWarmupDays() > 0) {
            limit = limit / 2;
        }
        if (d.getTodayCount() >= limit) {
            throw new BizException("域名 " + d.getDomain() + " 今日额度已满（" + d.getTodayCount() + "/" + limit + "）");
        }
        return d;
    }

    @Transactional
    public void deleteBox(Long id) {
        EmailBox b = boxRepo.findById(id).orElseThrow(() -> new BizException("邮箱不存在"));
        if ("BOUND".equals(b.getStatus())) {
            throw new BizException("该邮箱已绑定号码并交付，不能直接删除，请先回收");
        }
        boxRepo.delete(b);
        opLog.log("DELETE", "email-box:" + b.getAddress(), "删除邮箱");
    }

    /** 回收：已交付的邮箱到期后回到库存或作废 */
    @Transactional
    public EmailBox recycle(Long id, boolean backToStock) {
        EmailBox b = boxRepo.findById(id).orElseThrow(() -> new BizException("邮箱不存在"));
        b.setStatus(backToStock ? "UNUSED" : "EXPIRED");
        b.setMemberId(null);
        b.setMemberEmail(null);
        b.setOrderId(null);
        b.setSmsNumberId(null);
        b.setPhone(null);
        b.setDeliveredAt(null);
        b.setBoundAt(null);
        EmailBox saved = boxRepo.save(b);
        opLog.log("RECYCLE", "email-box:" + b.getAddress(), backToStock ? "回收回库存" : "回收并作废");
        return saved;
    }

    /**
     * 取验证码（会员自助页和客服后台都走这个）。
     * 命中后记 codeFetchCount + lastMailAt，异常高频能查出来。
     */
    @Transactional
    public Map<String, Object> fetchCode(Long id) {
        EmailBox b = boxRepo.findById(id).orElseThrow(() -> new BizException("邮箱不存在"));
        MailCodeReader.MailCode mc = mailCodeReader.fetchLatest(b.getAddress());
        b.setCodeFetchCount((b.getCodeFetchCount() == null ? 0 : b.getCodeFetchCount()) + 1);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("address", b.getAddress());
        res.put("fetchCount", b.getCodeFetchCount());
        if (mc == null) {
            res.put("code", null);
            res.put("message", "还没收到含验证码的邮件，稍等几秒再点一次");
            boxRepo.save(b);
            return res;
        }
        b.setLastMailAt(mc.receivedAt());
        boxRepo.save(b);
        res.put("code", mc.code());
        res.put("subject", mc.subject());
        res.put("from", mc.from());
        res.put("receivedAt", mc.receivedAt());
        res.put("message", "ok");
        opLog.log("FETCH_CODE", "email-box:" + b.getAddress(), "取验证码（第 " + b.getCodeFetchCount() + " 次）");
        return res;
    }

    /** 详情：明文密码只在这里解密，用于交付给会员（后台操作同样留痕） */
    @Transactional
    public Map<String, Object> reveal(Long id) {
        EmailBox b = boxRepo.findById(id).orElseThrow(() -> new BizException("邮箱不存在"));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", b.getId());
        res.put("address", b.getAddress());
        res.put("password", crypto.decrypt(b.getPasswordEnc()));
        res.put("phone", b.getPhone());
        res.put("status", b.getStatus());
        res.put("expireAt", b.getDeliveredAt() == null ? null : b.getDeliveredAt().plusDays(30));
        opLog.log("REVEAL", "email-box:" + b.getAddress(), "查看明文凭据");
        return res;
    }

    public Map<String, Object> summary() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("domains", domainRepo.count());
        m.put("activeDomains", domainRepo.countByStatus("ACTIVE"));
        m.put("total", boxRepo.count());
        m.put("unused", boxRepo.countByStatus("UNUSED"));
        m.put("delivered", boxRepo.countByStatus("DELIVERED"));
        m.put("bound", boxRepo.countByStatus("BOUND"));
        m.put("todayGenerated", boxRepo.countByCreatedAtAfter(LocalDateTime.now().toLocalDate().atStartOfDay()));
        return m;
    }

    private String randomPrefix(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(ALPHABET.charAt(RND.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    @SuppressWarnings("unused")
    private String randomPassword(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(PWD_ALPHABET.charAt(RND.nextInt(PWD_ALPHABET.length())));
        }
        return sb.toString();
    }
}
