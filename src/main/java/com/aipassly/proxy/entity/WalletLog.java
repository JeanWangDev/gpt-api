package com.aipassly.proxy.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * 余额流水
 */
@Getter
@Setter
@Entity
@Table(name = "wallet_log")
public class WalletLog extends BaseEntity {

    @Column(nullable = false)
    private Long memberId;

    @Column(length = 128)
    private String memberEmail;

    /** RECHARGE / CONSUME / REFUND / ADJUST */
    @Column(nullable = false, length = 16)
    private String type;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal beforeBalance;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal afterBalance;

    @Column(length = 255)
    private String remark;
}
