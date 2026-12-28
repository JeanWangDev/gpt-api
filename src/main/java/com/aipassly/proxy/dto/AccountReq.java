package com.aipassly.proxy.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 账号池新增/编辑入参。password / upstreamKey 为空表示不修改。
 */
public record AccountReq(
        String email,
        String password,
        String accountType,
        String region,
        String status,
        Integer maxConcurrent,
        LocalDateTime expireAt,
        String upstreamBaseUrl,
        String upstreamKey,
        String supplier,
        BigDecimal cost,
        Long planId,
        String planName,
        String remark
) {
}
