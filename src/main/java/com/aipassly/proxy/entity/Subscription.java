package com.aipassly.proxy.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 订阅记录：会员 -> 套餐 -> 分配到的账号
 */
@Getter
@Setter
@Entity
@Table(name = "subscription")
public class Subscription extends BaseEntity {

    @Column(nullable = false)
    private Long memberId;

    @Column(length = 128)
    private String memberEmail;

    @Column(nullable = false)
    private Long planId;

    @Column(length = 64)
    private String planName;

    /** 分配到的账号，可能为空（共享池/纯 API 套餐） */
    private Long accountId;

    @Column(length = 128)
    private String accountEmail;

    @Column(nullable = false)
    private LocalDateTime startAt;

    @Column(nullable = false)
    private LocalDateTime endAt;

    /** ACTIVE / EXPIRED / CANCELLED */
    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";

    private Long orderId;
}
