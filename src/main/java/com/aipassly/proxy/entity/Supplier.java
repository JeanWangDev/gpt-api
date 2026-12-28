package com.aipassly.proxy.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * 上游供应商（货源方）。
 *
 * 当前只有「号小二」一家，后续可加多家比价。
 * 接口未开通前 apiKeyEnc 留空，走人工采购 + 到货入库。
 */
@Getter
@Setter
@Entity
@Table(name = "supplier")
public class Supplier extends BaseEntity {

    /** 唯一编码，如 haoxiaoer */
    @Column(nullable = false, unique = true, length = 64)
    private String code;

    @Column(nullable = false, length = 64)
    private String name;

    /** 官网 / 下单地址 */
    @Column(length = 255)
    private String siteUrl;

    /** 对接方式：MANUAL 人工代购 / API 接口自动下单 */
    @Column(nullable = false, length = 16)
    private String mode = "MANUAL";

    @Column(length = 255)
    private String apiBase;

    /** API 密钥，AES 加密；不与前端交互 */
    @JsonIgnore
    @Column(length = 512)
    private String apiKeyEnc;

    /** 我方在该供应商的结算余额（元），人工登记，用于估算还能进多少货 */
    @Column(precision = 12, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO;

    /** 加价率：本地售价 = 上游成本 × 汇率 × rate（1.35 = 加 35%） */
    @Column(precision = 6, scale = 2)
    private BigDecimal markupRate = new BigDecimal("1.35");

    @Column(length = 128)
    private String contact;

    /** ON / OFF */
    @Column(nullable = false, length = 8)
    private String status = "ON";

    @Column(length = 500)
    private String remark;
}
