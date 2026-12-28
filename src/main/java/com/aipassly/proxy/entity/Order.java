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
 * 订单
 */
@Getter
@Setter
@Entity
@Table(name = "orders")
public class Order extends BaseEntity {

    @Column(nullable = false, unique = true, length = 40)
    private String orderNo;

    @Column(nullable = false)
    private Long memberId;

    @Column(length = 128)
    private String memberEmail;

    @Column(nullable = false)
    private Long planId;

    @Column(length = 64)
    private String planName;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount = BigDecimal.ZERO;

    /** MOCK / ALIPAY / WECHAT / USDT / BALANCE */
    @Column(nullable = false, length = 16)
    private String payType = "MOCK";

    /** 品类冗余：CHATGPT / GMAIL / OUTLOOK / APPLE_ID */
    @Column(length = 16)
    private String category;

    /** 代充目标账号（客户自己的 ChatGPT / Apple 账号） */
    @Column(length = 128)
    private String targetAccount;

    /**
     * 代充授权凭据：客户从 chatgpt.com/api/auth/session 拿到的 accessToken。
     * 只用于本次代充，AES 加密存库，接口永不返回明文（后台单独走授权接口取）。
     */
    @JsonIgnore
    @Column(columnDefinition = "text")
    private String authTokenEnc;

    /** 客户提交授权的时间：24 小时内有效，超时要重新拿一次 */
    private LocalDateTime authAt;

    /**
     * 授权校验结果：VALID 有效 / EXPIRED 已过期 / INVALID 无效 / UNVERIFIED 未联网校验
     * 前台粘贴时就校验一次，后台点「重新校验」可再验
     */
    @Column(length = 16)
    private String authStatus;

    /** 最近一次校验时间 */
    private LocalDateTime authCheckedAt;

    /** token 里读到的账号当前档位（free / plus / pro 等），用于防止给已 Plus 的号重复充 */
    @Column(length = 32)
    private String authPlanType;

    /** 代充完成后的履约明细：上游渠道（号小二等）、上游单号、完成时间 */
    @Column(length = 64)
    private String topupSupplier;

    @Column(length = 128)
    private String upstreamOrderNo;

    private LocalDateTime topupAt;

    /** 这次充值对应的会员到期日（完成时间 + 套餐天数），给客户和售后看 */
    private LocalDateTime topupEndAt;

    /** NONE 无需履约 / WAIT_TOPUP 待人工充值 / WAIT_STOCK 缺货待发 / DONE 已交付 */
    @Column(length = 16)
    private String fulfillStatus = "NONE";

    @Column(length = 255)
    private String fulfillNote;

    /** 本单采购成本，用于毛利核算 */
    @Column(precision = 12, scale = 2)
    private BigDecimal cost;

    /** PENDING / PAID / CANCELLED / REFUNDED */
    @Column(nullable = false, length = 16)
    private String status = "PENDING";

    /** 第三方交易号，方便对账 */
    @Column(length = 128)
    private String tradeNo;

    private LocalDateTime paidAt;

    private LocalDateTime refundAt;

    @Column(length = 255)
    private String remark;
}
