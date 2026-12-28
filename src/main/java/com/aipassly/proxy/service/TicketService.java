package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import com.aipassly.proxy.entity.MemberUser;
import com.aipassly.proxy.entity.Ticket;
import com.aipassly.proxy.repository.MemberUserRepository;
import com.aipassly.proxy.repository.TicketRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 工单：会员提交、客服回复、关闭。
 *
 * 一条规则要守住：工单类型固定枚举，不接受自由分类。
 * 不然统计不出"收不到码占 60%"，也就不知道该去换供应商还是该去改流程页文案。
 */
@Service
@RequiredArgsConstructor
public class TicketService {

    private static final List<String> OPEN_STATUS = List.of("OPEN", "PROCESSING");

    private final TicketRepository repo;
    private final MemberUserRepository memberRepo;
    private final OpLogService opLog;

    /* ---------------- 会员侧 ---------------- */

    @Transactional
    public Ticket create(Long memberId, String type, String title, String content,
                         Long orderId, Long emailBoxId, String phone, boolean urgent) {
        MemberUser m = memberRepo.findById(memberId).orElseThrow(() -> new BizException("会员不存在"));
        long pending = repo.countByMemberIdAndStatusIn(memberId, OPEN_STATUS);
        if (pending >= 3) {
            throw new BizException("你有 " + pending + " 个工单还没处理完，等客服回复后再提新的");
        }
        Ticket t = new Ticket();
        t.setTicketNo("TK" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMddHHmmss"))
                + UUID.randomUUID().toString().substring(0, 4).toUpperCase());
        t.setMemberId(m.getId());
        t.setMemberEmail(m.getEmail());
        t.setType(normalizeType(type));
        t.setTitle(title == null || title.isBlank() ? "会员提交的工单" : title.trim());
        t.setContent(content);
        t.setPriority(urgent ? "URGENT" : "NORMAL");
        t.setStatus("OPEN");
        t.setOrderId(orderId);
        t.setEmailBoxId(emailBoxId);
        t.setPhone(phone);
        Ticket saved = repo.save(t);
        opLog.log("TICKET", "ticket:" + saved.getTicketNo(), "会员提交：" + saved.getTitle());
        return saved;
    }

    public List<Ticket> myTickets(Long memberId) {
        return repo.findByMemberIdOrderByIdDesc(memberId);
    }

    private String normalizeType(String type) {
        List<String> allowed = List.of("CODE_FAIL", "NUMBER_DEAD", "REFUND", "LOGIN", "OTHER");
        return allowed.contains(type) ? type : "OTHER";
    }

    /* ---------------- 后台侧 ---------------- */

    public Page<Ticket> page(String kw, String status, String type, int page, int size) {
        return repo.search(kw, status, type, PageRequest.of(Math.max(page - 1, 0), size));
    }

    public Map<String, Object> summary() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("open", repo.countByStatus("OPEN"));
        m.put("processing", repo.countByStatus("PROCESSING"));
        m.put("done", repo.countByStatus("DONE"));
        m.put("closed", repo.countByStatus("CLOSED"));
        m.put("pending", repo.countByStatusIn(OPEN_STATUS));
        return m;
    }

    /** 回复即转处理中；标 resolved=true 直接结单 */
    @Transactional
    public Ticket reply(Long id, String reply, boolean resolved, String handler) {
        Ticket t = repo.findById(id).orElseThrow(() -> new BizException("工单不存在"));
        if ("CLOSED".equals(t.getStatus())) {
            throw new BizException("工单已关闭，不能再回复");
        }
        t.setReply(reply);
        t.setHandler(handler);
        t.setHandledAt(LocalDateTime.now());
        t.setStatus(resolved ? "DONE" : "PROCESSING");
        Ticket saved = repo.save(t);
        opLog.log("TICKET_REPLY", "ticket:" + t.getTicketNo(), resolved ? "回复并结单" : "回复");
        return saved;
    }

    @Transactional
    public Ticket close(Long id) {
        Ticket t = repo.findById(id).orElseThrow(() -> new BizException("工单不存在"));
        t.setStatus("CLOSED");
        t.setHandledAt(LocalDateTime.now());
        Ticket saved = repo.save(t);
        opLog.log("TICKET_CLOSE", "ticket:" + t.getTicketNo(), "关闭工单");
        return saved;
    }

    /** 会员确认解决 */
    @Transactional
    public Ticket rate(Long memberId, Long id, boolean satisfied) {
        Ticket t = repo.findById(id).orElseThrow(() -> new BizException("工单不存在"));
        if (!t.getMemberId().equals(memberId)) {
            throw new BizException("无权操作该工单");
        }
        t.setSatisfied(satisfied ? 1 : 0);
        if (satisfied) {
            t.setStatus("DONE");
        }
        return repo.save(t);
    }
}
