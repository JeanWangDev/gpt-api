package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import com.aipassly.proxy.common.CryptoUtil;
import com.aipassly.proxy.dto.AccountReq;
import com.aipassly.proxy.entity.AiAccount;
import com.aipassly.proxy.entity.MemberUser;
import com.aipassly.proxy.repository.AiAccountRepository;
import com.aipassly.proxy.repository.MemberUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 账号池核心业务：CRUD、批量导入、分配、回收、健康检查
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountService {

    private final AiAccountRepository repo;
    private final MemberUserRepository memberRepo;
    private final CryptoUtil crypto;
    private final OpLogService opLog;

    public Page<AiAccount> page(String kw, String status, String type, String region, String category, int page, int size) {
        return repo.search(kw, status, type, region, category, PageRequest.of(Math.max(page - 1, 0), size));
    }

    public AiAccount get(Long id) {
        return repo.findById(id).orElseThrow(() -> new BizException("账号不存在"));
    }

    @Transactional
    public AiAccount create(AccountReq req) {
        if (req.email() == null || req.email().isBlank()) {
            throw new BizException("邮箱不能为空");
        }
        AiAccount a = new AiAccount();
        apply(a, req, true);
        AiAccount saved = repo.save(a);
        opLog.log("CREATE", "account:" + saved.getEmail(), "新增账号池记录");
        return saved;
    }

    @Transactional
    public AiAccount update(Long id, AccountReq req) {
        AiAccount a = get(id);
        apply(a, req, false);
        AiAccount saved = repo.save(a);
        opLog.log("UPDATE", "account:" + saved.getEmail(), "修改账号池记录");
        return saved;
    }

    private void apply(AiAccount a, AccountReq req, boolean isNew) {
        if (req.email() != null && !req.email().isBlank()) {
            a.setEmail(req.email().trim());
        }
        // 密码留空表示不修改，避免编辑时把密码清掉
        if (req.password() != null && !req.password().isBlank()) {
            a.setPasswordEnc(crypto.encrypt(req.password()));
        }
        if (req.accountType() != null) {
            a.setAccountType(req.accountType());
        }
        if (req.region() != null) {
            a.setRegion(req.region());
        }
        if (req.status() != null) {
            a.setStatus(req.status());
        }
        if (req.maxConcurrent() != null) {
            a.setMaxConcurrent(req.maxConcurrent());
        }
        if (isNew || req.expireAt() != null) {
            a.setExpireAt(req.expireAt());
        }
        if (req.upstreamBaseUrl() != null) {
            a.setUpstreamBaseUrl(req.upstreamBaseUrl().isBlank() ? null : req.upstreamBaseUrl().trim());
        }
        if (req.upstreamKey() != null && !req.upstreamKey().isBlank()) {
            a.setUpstreamKeyEnc(crypto.encrypt(req.upstreamKey().trim()));
        }
        if (req.supplier() != null) {
            a.setSupplier(req.supplier());
        }
        if (req.cost() != null) {
            a.setCost(req.cost());
        }
        if (req.planId() != null) {
            a.setPlanId(req.planId());
        }
        if (req.planName() != null) {
            a.setPlanName(req.planName());
        }
        if (req.remark() != null) {
            a.setRemark(req.remark());
        }
        if (isNew && a.getExpireAt() == null) {
            a.setExpireAt(LocalDateTime.now().plusDays(30));
        }
    }

    @Transactional
    public void delete(Long id) {
        AiAccount a = get(id);
        repo.delete(a);
        opLog.log("DELETE", "account:" + a.getEmail(), "删除账号池记录");
    }

    /**
     * 批量导入：CSV 或手工粘贴，每行 email,password,region,type
     */
    @Transactional
    public int batchImport(String rawText) {
        return batchImport(rawText, "CHATGPT");
    }

    /** 批量导入：按行 email,password,region,type，品类由调用方统一指定 */
    @Transactional
    public int batchImport(String rawText, String category) {
        if (rawText == null || rawText.isBlank()) {
            throw new BizException("导入内容为空");
        }
        String cat = category == null || category.isBlank() ? "CHATGPT" : category.trim().toUpperCase();
        List<AiAccount> list = new ArrayList<>();
        String[] lines = rawText.split("\\r?\\n");
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) {
                continue;
            }
            String[] c = t.split("[,，\\t]");
            String email = c[0].trim();
            if (email.isEmpty()) {
                continue;
            }
            AiAccount a = new AiAccount();
            a.setEmail(email);
            a.setCategory(cat);
            if (c.length > 1 && !c[1].isBlank()) {
                a.setPasswordEnc(crypto.encrypt(c[1].trim()));
            }
            a.setRegion(c.length > 2 && !c[2].isBlank() ? c[2].trim().toUpperCase() : "US");
            a.setAccountType(c.length > 3 && !c[3].isBlank() ? c[3].trim().toUpperCase() : "PRIVATE");
            a.setStatus("AVAILABLE");
            list.add(a);
        }
        if (list.isEmpty()) {
            throw new BizException("没有解析到有效行");
        }
        repo.saveAll(list);
        opLog.log("IMPORT", "account", "批量导入 " + list.size() + " 条 / " + cat);
        return list.size();
    }

    /** 把账号分配给会员（独享） */
    @Transactional
    public AiAccount assign(Long accountId, Long memberId, Integer days) {
        AiAccount a = get(accountId);
        MemberUser m = memberRepo.findById(memberId).orElseThrow(() -> new BizException("会员不存在"));
        a.setBuyerId(m.getId());
        a.setBuyerEmail(m.getEmail());
        a.setStatus("IN_USE");
        int d = days == null || days <= 0 ? 30 : days;
        a.setExpireAt(LocalDateTime.now().plusDays(d));
        repo.save(a);

        // 顺带续会员到期时间
        LocalDateTime target = LocalDateTime.now().plusDays(d);
        if (m.getExpireAt() == null || m.getExpireAt().isBefore(target)) {
            m.setExpireAt(target);
            memberRepo.save(m);
        }
        opLog.log("ASSIGN", "account:" + a.getEmail(), "分配给 " + m.getEmail() + " / " + d + " 天");
        return a;
    }

    @Transactional
    public AiAccount release(Long accountId) {
        AiAccount a = get(accountId);
        a.setBuyerId(null);
        a.setBuyerEmail(null);
        a.setStatus("AVAILABLE");
        repo.save(a);
        opLog.log("RELEASE", "account:" + a.getEmail(), "回收账号");
        return a;
    }

    /** 单个健康检查 */
    @Transactional
    public AiAccount check(Long id) {
        AiAccount a = get(id);
        doCheck(a);
        return repo.save(a);
    }

    /** 全量健康检查 */
    @Transactional
    public int checkAll() {
        List<AiAccount> list = repo.findAll();
        for (AiAccount a : list) {
            if ("DISABLED".equals(a.getStatus())) {
                continue;
            }
            doCheck(a);
        }
        repo.saveAll(list);
        opLog.log("CHECK", "account", "全量健康检查 " + list.size() + " 条");
        return list.size();
    }

    /**
     * 真检测：配了上游 Key 就打一次 /v1/models；没配就按时效和状态做静态打分。
     */
    private void doCheck(AiAccount a) {
        a.setLastCheckAt(LocalDateTime.now());
        if ("DISABLED".equals(a.getStatus())) {
            a.setLastCheckMsg("已手动停用，跳过");
            return;
        }
        if (a.getExpireAt() != null && a.getExpireAt().isBefore(LocalDateTime.now())) {
            a.setStatus("EXPIRED");
            a.setHealthScore(0);
            a.setLastCheckMsg("账号已过有效期");
            return;
        }
        String key = crypto.decrypt(a.getUpstreamKeyEnc());
        if (key.isEmpty()) {
            a.setHealthScore("AVAILABLE".equals(a.getStatus()) ? 85 : a.getHealthScore());
            a.setLastCheckMsg("未配置上游 Key，仅做静态检测");
            return;
        }
        String base = a.getUpstreamBaseUrl() == null || a.getUpstreamBaseUrl().isBlank()
                ? "https://api.openai.com" : a.getUpstreamBaseUrl();
        try {
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(5000);
            factory.setReadTimeout(8000);
            RestClient client = RestClient.builder().requestFactory(factory).build();
            String body = client.get()
                    .uri(base + "/v1/models")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
                    .retrieve()
                    .body(String.class);
            a.setHealthScore(100);
            a.setStatus("AVAILABLE");
            a.setLastCheckMsg("上游连通正常，返回 " + (body == null ? 0 : body.length()) + " 字节");
        } catch (Exception e) {
            a.setHealthScore(20);
            a.setStatus("ABNORMAL");
            a.setLastCheckMsg("上游检测失败：" + e.getMessage());
        }
    }

    /** 静态评分兜底：没有任何上游信息时，按状态给一个不太离谱的健康分 */
    public int staticScore(AiAccount a) {
        return "AVAILABLE".equals(a.getStatus()) ? 85 : 40;
    }
}
