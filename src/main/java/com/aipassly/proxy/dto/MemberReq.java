package com.aipassly.proxy.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 会员新增/编辑入参
 */
public record MemberReq(
        String email,
        String password,
        String nickname,
        String status,
        BigDecimal balance,
        LocalDateTime expireAt,
        Long apiQuota,
        String remark
) {
}
