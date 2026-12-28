package com.aipassly.proxy.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 号码库存。
 * 两种型态：
 *  - ONE_TIME：一次性激活号，只用于首次注册收码，收不到码要能 cancel 退款，收完即弃；
 *  - RENTAL  ：长期租用号（物理卡/私有号），会员换设备、异地登录时的二次验证靠它。
 */
@Getter
@Setter
@Entity
@Table(name = "sms_number")
public class SmsNumber extends BaseEntity {

    /** ONE_TIME / RENTAL */
    @Column(nullable = false, length = 16)
    private String type = "ONE_TIME";

    /** MOCK / FIVESIM / GOTSMS */
    @Column(nullable = false, length = 16)
    private String provider = "MOCK";

    /** 供应商侧订单号：查码、取消全部靠它 */
    @Column(length = 64)
    private String providerOrderId;

    @Column(nullable = false, length = 32)
    private String phone;

    @Column(length = 16)
    private String country;

    /** 供应商侧的服务代码（OpenAI 等），换供应商时同一个服务代码不同 */
    @Column(length = 64)
    private String product;

    /**
     * PENDING 待用 / ACTIVE 可用 / CODE_RECEIVED 已收码 /
     * EXPIRED 已失效 / CANCELLED 已取消退款 / FAILED 拉号失败 / REVOKED 已作废（退款回收，不复用）
     */
    @Column(nullable = false, length = 16)
    private String status = "PENDING";

    /** 最近一次收到的验证码 */
    @Column(length = 16)
    private String code;

    private LocalDateTime codeAt;

    /** 本次购买的天数（一次性号填 0），续租时累加 */
    @Column(nullable = false)
    private Integer rentDays = 0;

    /** 续租次数。用来判断这个号还能不能续、以及算这单的真实毛利 */
    @Column(nullable = false)
    private Integer renewCount = 0;

    /** 累计成本（首次采购 + 每次续租），毛利报表看这个 */
    @Column(precision = 10, scale = 2)
    private BigDecimal totalCost = BigDecimal.ZERO;

    /** 最近一次续租时间 */
    private LocalDateTime renewedAt;

    /** 采购成本（美元折算人民币后的值，算毛利用） */
    @Column(precision = 10, scale = 2)
    private BigDecimal cost = BigDecimal.ZERO;

    /** 供应商侧到期时间：一次性号一般 5-30 分钟，租用号按天 */
    private LocalDateTime expireAt;

    /** 已绑定到哪个邮箱 */
    private Long emailBoxId;

    private Long memberId;

    private Long orderId;

    @Column(length = 255)
    private String remark;
}
