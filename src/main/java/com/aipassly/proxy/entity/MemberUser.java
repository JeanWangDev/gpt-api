package com.aipassly.proxy.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 前台会员（你的客户）
 */
@Getter
@Setter
@Entity
@Table(name = "member_user")
public class MemberUser extends BaseEntity {

    @Column(nullable = false, unique = true, length = 128)
    private String email;

    @JsonIgnore
    @Column(length = 128)
    private String password;

    @Column(length = 64)
    private String nickname;

    /** ACTIVE / DISABLED */
    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";

    /** 余额，退款/充值都走这里 */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO;

    /** 会员整体到期时间（取最晚的订阅） */
    private LocalDateTime expireAt;

    /** 接口额度：总量 / 已用（token 数） */
    @Column(nullable = false)
    private Long apiQuota = 0L;

    @Column(nullable = false)
    private Long apiUsed = 0L;

    @Column(length = 255)
    private String remark;

    private LocalDateTime lastLoginAt;
}
