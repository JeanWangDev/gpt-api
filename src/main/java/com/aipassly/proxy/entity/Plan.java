package com.aipassly.proxy.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * 套餐：面向哪个 ChatGPT 会员档位 + 交付什么资源
 */
@Getter
@Setter
@Entity
@Table(name = "plan")
public class Plan extends BaseEntity {

    @Column(nullable = false, length = 64)
    private String name;

    /** 唯一编码，前端下单用 */
    @Column(nullable = false, unique = true, length = 64)
    private String code;

    /** 交付形态：ONCE 一次性号码 / RENTAL 长期租号 / MAIL 仅邮箱 */
    @Column(nullable = false, length = 16)
    private String type = "ONCE";

    /** 商品品类：CHATGPT / GMAIL / OUTLOOK / APPLE_ID */
    @Column(length = 16)
    private String category = "CHATGPT";

    /** 交付方式：STOCK 从账号池发放 / TOPUP 人工充值到客户自己的账号 */
    @Column(length = 16)
    private String fulfillMode = "STOCK";

    /** 上游（号小二）SKU 标识，接口开通后对齐填写 */
    @Column(length = 64)
    private String supplierSku;

    /** 上游采购成本（元），用于毛利核算 */
    @Column(precision = 12, scale = 2)
    private BigDecimal cost;

    /** 目标会员档位：PLUS / GO / PRO / TEAM / NONE（NONE = 不含会员，只卖资源） */
    @Column(length = 16)
    private String product = "PLUS";

    /** 账号形态：PRIVATE 独享 / SHARED 共享 / NONE 仅邮箱 */
    @Column(length = 16)
    private String accountMode = "PRIVATE";

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price = BigDecimal.ZERO;

    /** 有效天数 */
    @Column(nullable = false)
    private Integer days = 30;

    /** 并发数 */
    @Column(nullable = false)
    private Integer concurrent = 1;

    /** API 套餐的 token 额度，0 表示不限 */
    @Column(nullable = false)
    private Long tokenQuota = 0L;

    /** 每日调用上限，0 表示不限 */
    @Column(nullable = false)
    private Integer dailyLimit = 0;

    @Column(length = 500)
    private String description;

    /** 一句话定位，官网那种副标题："享受更多使用额度" */
    @Column(length = 120)
    private String tagline;

    /** 该档包含的功能清单，一行一条，前端渲染成 ✓ 列表 */
    @Column(columnDefinition = "TEXT")
    private String features;

    /** 官方月价（美元），用于卡片上标注"官网 US$8/月"对照 */
    @Column(precision = 10, scale = 2)
    private BigDecimal officialUsd;

    /** ON / OFF */
    @Column(nullable = false, length = 8)
    private String status = "ON";

    @Column(nullable = false)
    private Integer sortNo = 0;
}
