package com.aipassly.proxy.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * 邮箱域名（catch-all）。
 * 一个域名下可以无限生成地址，但必须限流：
 * 同一域名一天开出太多地址，会被目标平台判定为一次性邮箱域名，整个域名被拉黑。
 */
@Getter
@Setter
@Entity
@Table(name = "mail_domain")
public class EmailDomain extends BaseEntity {

    @Column(nullable = false, unique = true, length = 128)
    private String domain;

    /** ACTIVE / PAUSED / BLOCKED */
    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";

    /** 单日最多在该域名下开出的地址数 */
    @Column(nullable = false)
    private Integer dailyLimit = 30;

    /** 今日已开出的地址数，每天 0 点清零 */
    @Column(nullable = false)
    private Integer todayCount = 0;

    /** 预热天数：新域名前 N 天，实际限流 = dailyLimit / 2 */
    @Column(nullable = false)
    private Integer warmupDays = 0;

    /** MX / SPF 是否配好 */
    @Column(nullable = false)
    private Boolean spfOk = false;

    /** DKIM / DMARC 是否配好 */
    @Column(nullable = false)
    private Boolean dkimOk = false;

    @Column(length = 255)
    private String remark;
}
