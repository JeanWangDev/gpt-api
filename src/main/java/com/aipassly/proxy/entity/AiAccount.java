package com.aipassly.proxy.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 虚拟账号池（核心表）
 * 一条记录 = 一个可分配的上游账号 / 上游 Key
 */
@Getter
@Setter
@Entity
@Table(name = "ai_account", indexes = {
        @Index(name = "idx_account_status", columnList = "status"),
        @Index(name = "idx_account_buyer", columnList = "buyerId")
})
public class AiAccount extends BaseEntity {

    /** 登录邮箱（同时作为业务主键的展示值） */
    @Column(nullable = false, length = 128)
    private String email;

    /** 账号密码，AES 加密后落库；不出接口 */
    @JsonIgnore
    @Column(length = 512)
    private String passwordEnc;

    /** 品类：CHATGPT / GMAIL / OUTLOOK / APPLE_ID */
    @Column(length = 16)
    private String category = "CHATGPT";

    /**
     * SHARED  共享号（可多卖）
     * PRIVATE 独享号（只能绑一个会员）
     * API_KEY 纯 Key 池（无账号密码，只走上游 Key）
     */
    @Column(nullable = false, length = 16)
    private String accountType = "SHARED";

    /** 地区，如 US / JP / SG */
    @Column(length = 16)
    private String region;

    /**
     * AVAILABLE 可用
     * IN_USE    已占用
     * EXPIRED   已到期
     * ABNORMAL  异常（风控/封号/掉线）
     * DISABLED  手动停用
     */
    @Column(nullable = false, length = 16)
    private String status = "AVAILABLE";

    /** 绑定套餐 */
    private Long planId;

    @Column(length = 64)
    private String planName;

    /** 绑定的会员（独享号才有值） */
    private Long buyerId;

    /** 发放这笔账号的订单 id（退款回收用） */
    private Long orderId;

    @Column(length = 128)
    private String buyerEmail;

    /** 到期时间；null 表示永久 */
    private LocalDateTime expireAt;

    /** 最大并发数（共享号限流用） */
    @Column(nullable = false)
    private Integer maxConcurrent = 1;

    /** 已售份数（共享号） */
    @Column(nullable = false)
    private Integer soldCount = 0;

    @Column(nullable = false)
    private Long todayCalls = 0L;

    @Column(nullable = false)
    private Long totalCalls = 0L;

    /** 0-100，健康检查打分，低于 60 前端标红 */
    @Column(nullable = false)
    private Integer healthScore = 100;

    private LocalDateTime lastCheckAt;

    @Column(length = 255)
    private String lastCheckMsg;

    /** 上游地址与 Key：API_KEY 类型必须填；账号类型可留空走默认 */
    @Column(length = 255)
    private String upstreamBaseUrl;

    @JsonIgnore
    @Column(length = 512)
    private String upstreamKeyEnc;

    /** 所属供应商/成本价，方便算毛利 */
    @Column(length = 64)
    private String supplier;

    @Column(precision = 12, scale = 2)
    private BigDecimal cost;

    @Column(length = 500)
    private String remark;

    /** 列表展示用的密码掩码 */
    @Transient
    public String getPasswordMask() {
        return passwordEnc == null || passwordEnc.isEmpty() ? "未设置" : "••••••••";
    }

    /** 是否配了上游 Key */
    @Transient
    public boolean isHasUpstreamKey() {
        return upstreamKeyEnc != null && !upstreamKeyEnc.isEmpty();
    }
}
