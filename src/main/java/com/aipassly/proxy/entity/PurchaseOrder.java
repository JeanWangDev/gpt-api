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
 * 采购单：我方向上游进货的一笔记录。
 *
 * 入账口径：
 *  - 邮箱 / Apple ID 类：到货后把「账号,密码」逐行入库到 ai_account，会员下单时从这里发；
 *  - 代充类（CHATGPT TOPUP）：只记支出与成本，交付靠人工去上游充值。
 */
@Getter
@Setter
@Entity
@Table(name = "purchase_order")
public class PurchaseOrder extends BaseEntity {

    @Column(nullable = false, unique = true, length = 40)
    private String orderNo;

    private Long supplierId;

    @Column(length = 64)
    private String supplierName;

    /** 上游商品名 / SKU 标识，和 Plan.supplierSku 对齐 */
    @Column(length = 128)
    private String sku;

    /** CHATGPT / GMAIL / OUTLOOK / APPLE_ID */
    @Column(length = 16)
    private String category;

    @Column(nullable = false)
    private Integer qty = 1;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal unitCost = BigDecimal.ZERO;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount = BigDecimal.ZERO;

    /** WAIT 待到货 / DONE 已入库 / CANCELLED 已取消 */
    @Column(nullable = false, length = 16)
    private String status = "WAIT";

    /** 到货内容原文（账号,密码 一行一条），AES 加密保存 */
    @JsonIgnore
    @Column(columnDefinition = "TEXT")
    private String deliveredTextEnc;

    /** 入库成功条数 */
    @Column(nullable = false)
    private Integer receivedQty = 0;

    private LocalDateTime receivedAt;

    @Column(length = 255)
    private String note;
}
