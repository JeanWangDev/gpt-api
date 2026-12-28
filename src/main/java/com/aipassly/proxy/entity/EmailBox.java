package com.aipassly.proxy.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 邮箱库存：平台在自有域名下生成的一个可用邮箱地址。
 * 一个邮箱 = 会员在第三方服务上的登录主体，卖出后就与会员、号码绑定。
 */
@Getter
@Setter
@Entity
@Table(name = "email_box")
public class EmailBox extends BaseEntity {

    @Column(nullable = false, unique = true, length = 160)
    private String address;

    /** 邮箱密码（AES 加密存储），交付给会员时解密展示一次 */
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(length = 255)
    private String passwordEnc;

    @Column(nullable = false)
    private Long domainId;

    @Column(length = 128)
    private String domain;

    /** UNUSED 可用 / DELIVERED 已交付 / BOUND 已绑号 / EXPIRED 过期回收 / DISABLED 停用 / REVOKED 退款作废 */
    @Column(nullable = false, length = 16)
    private String status = "UNUSED";

    private Long memberId;

    @Column(length = 128)
    private String memberEmail;

    private Long orderId;

    /** 已绑定的号码 id */
    private Long smsNumberId;

    /** 已绑定的号码（冗余便于展示） */
    @Column(length = 32)
    private String phone;

    private LocalDateTime deliveredAt;

    private LocalDateTime boundAt;

    /** 会员点了多少次"取验证码"，用于识别异常薅羊毛 */
    @Column(nullable = false)
    private Integer codeFetchCount = 0;

    /** 会员自助换号次数，默认一单最多 2 次，防薅号 */
    @Column(nullable = false)
    private Integer numberChangeCount = 0;

    /** 最近一次收到邮件的时间 */
    private LocalDateTime lastMailAt;

    @Column(length = 255)
    private String remark;
}
