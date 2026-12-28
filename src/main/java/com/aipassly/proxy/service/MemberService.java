package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import com.aipassly.proxy.dto.MemberReq;
import com.aipassly.proxy.entity.MemberUser;
import com.aipassly.proxy.entity.WalletLog;
import com.aipassly.proxy.repository.MemberUserRepository;
import com.aipassly.proxy.repository.WalletLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 会员管理 + 余额变动（所有余额变化都写流水）
 */
@Service
@RequiredArgsConstructor
public class MemberService {

    private final MemberUserRepository repo;
    private final WalletLogRepository walletRepo;
    private final PasswordEncoder encoder;
    private final OpLogService opLog;

    public Page<MemberUser> page(String kw, String status, int page, int size) {
        return repo.search(kw, status, PageRequest.of(Math.max(page - 1, 0), size));
    }

    public MemberUser get(Long id) {
        return repo.findById(id).orElseThrow(() -> new BizException("会员不存在"));
    }

    public List<WalletLog> walletLogs(Long memberId) {
        return walletRepo.findTop50ByMemberIdOrderByIdDesc(memberId);
    }

    @Transactional
    public MemberUser create(MemberReq req) {
        if (req.email() == null || req.email().isBlank()) {
            throw new BizException("邮箱不能为空");
        }
        if (repo.existsByEmail(req.email())) {
            throw new BizException("该邮箱已存在");
        }
        MemberUser m = new MemberUser();
        m.setEmail(req.email().trim());
        m.setPassword(encoder.encode(req.password() == null || req.password().isBlank() ? "123456" : req.password()));
        m.setNickname(req.nickname());
        m.setStatus(req.status() == null ? "ACTIVE" : req.status());
        m.setBalance(req.balance() == null ? BigDecimal.ZERO : req.balance());
        m.setExpireAt(req.expireAt() == null ? LocalDateTime.now().plusDays(30) : req.expireAt());
        m.setApiQuota(req.apiQuota() == null ? 0L : req.apiQuota());
        m.setRemark(req.remark());
        MemberUser saved = repo.save(m);
        opLog.log("CREATE", "member:" + saved.getEmail(), "新增会员");
        return saved;
    }

    @Transactional
    public MemberUser update(Long id, MemberReq req) {
        MemberUser m = get(id);
        if (req.email() != null && !req.email().isBlank()) {
            m.setEmail(req.email());
        }
        if (req.password() != null && !req.password().isBlank()) {
            m.setPassword(encoder.encode(req.password()));
        }
        if (req.nickname() != null) {
            m.setNickname(req.nickname());
        }
        if (req.status() != null) {
            m.setStatus(req.status());
        }
        if (req.expireAt() != null) {
            m.setExpireAt(req.expireAt());
        }
        if (req.apiQuota() != null) {
            m.setApiQuota(req.apiQuota());
        }
        if (req.remark() != null) {
            m.setRemark(req.remark());
        }
        repo.save(m);
        opLog.log("UPDATE", "member:" + m.getEmail(), "修改会员");
        return m;
    }

    @Transactional
    public void delete(Long id) {
        MemberUser m = get(id);
        repo.delete(m);
        opLog.log("DELETE", "member:" + m.getEmail(), "删除会员");
    }

    /**
     * 手工调账：正数加、负数减。必须带备注，方便以后对账。
     */
    @Transactional
    public MemberUser adjustBalance(Long id, BigDecimal amount, String remark, String type) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) == 0) {
            throw new BizException("金额不能为 0");
        }
        MemberUser m = get(id);
        BigDecimal before = m.getBalance() == null ? BigDecimal.ZERO : m.getBalance();
        BigDecimal after = before.add(amount);
        if (after.compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException("扣减后余额不能为负");
        }
        m.setBalance(after);
        repo.save(m);

        WalletLog l = new WalletLog();
        l.setMemberId(m.getId());
        l.setMemberEmail(m.getEmail());
        l.setType(type == null ? (amount.signum() > 0 ? "RECHARGE" : "CONSUME") : type);
        l.setAmount(amount);
        l.setBeforeBalance(before);
        l.setAfterBalance(after);
        l.setRemark(remark);
        walletRepo.save(l);

        opLog.log("ADJUST", "member:" + m.getEmail(),
                "余额 " + before + " -> " + after + "，备注：" + remark);
        return m;
    }
}
