package com.aipassly.proxy.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 工单：会员在自己设备上卡住时唯一的求助入口。
 *
 * 客服成本 80% 都来自这四类：收不到码、号码失效、想退款、登录不上。
 * 所以 type 直接按这四类分，别做成自由输入，否则分不了优先级也统计不出问题分布。
 */
@Getter
@Setter
@Entity
@Table(name = "ticket", indexes = {
        @Index(name = "idx_ticket_member", columnList = "memberId"),
        @Index(name = "idx_ticket_status", columnList = "status")
})
public class Ticket extends BaseEntity {

    @Column(nullable = false, unique = true, length = 40)
    private String ticketNo;

    @Column(nullable = false)
    private Long memberId;

    @Column(length = 128)
    private String memberEmail;

    /** CODE_FAIL 收不到码 / NUMBER_DEAD 号码失效 / REFUND 退款 / LOGIN 登录问题 / OTHER */
    @Column(nullable = false, length = 16)
    private String type = "OTHER";

    @Column(nullable = false, length = 120)
    private String title;

    @Column(length = 2000)
    private String content;

    /** NORMAL / URGENT */
    @Column(nullable = false, length = 8)
    private String priority = "NORMAL";

    /** OPEN 待处理 / PROCESSING 处理中 / DONE 已解决 / CLOSED 已关闭 */
    @Column(nullable = false, length = 16)
    private String status = "OPEN";

    /** 关联对象，客服用一眼定位问题，不用来回问 */
    private Long orderId;
    private Long emailBoxId;

    @Column(length = 32)
    private String phone;

    @Column(length = 2000)
    private String reply;

    @Column(length = 64)
    private String handler;

    private LocalDateTime handledAt;

    /** 会员确认是否解决：1 已解决 0 未解决，null 未评价 */
    private Integer satisfied;
}
