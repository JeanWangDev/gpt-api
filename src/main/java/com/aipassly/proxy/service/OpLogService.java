package com.aipassly.proxy.service;

import com.aipassly.proxy.entity.OpLog;
import com.aipassly.proxy.repository.OpLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 后台操作留痕。所有写操作都过这里，出事能查到是谁干的。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OpLogService {

    private final OpLogRepository repo;

    /**
     * 写一条操作日志。
     *
     * 独立事务：日志写失败（字段超长、连接抖动等）绝不能把调用方的业务事务标记成
     * rollback-only —— 之前这里把「查看账号密码」这种只读操作整单回滚过。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = Exception.class)
    public void log(String action, String target, String detail) {
        try {
            OpLog l = new OpLog();
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            l.setOperator(auth == null ? "system" : String.valueOf(auth.getName()));
            l.setAction(action);
            l.setTarget(target);
            l.setDetail(detail);
            l.setIp(currentIp());
            repo.save(l);
        } catch (Exception e) {
            log.warn("写操作日志失败: {}", e.getMessage());
        }
    }

    public Page<OpLog> page(String kw, int page, int size) {
        return repo.search(kw, PageRequest.of(Math.max(page - 1, 0), size));
    }

    private String currentIp() {
        try {
            ServletRequestAttributes attrs =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs == null) {
                return "-";
            }
            String ip = attrs.getRequest().getHeader("X-Forwarded-For");
            return ip == null ? attrs.getRequest().getRemoteAddr() : ip.split(",")[0].trim();
        } catch (Exception e) {
            return "-";
        }
    }
}
