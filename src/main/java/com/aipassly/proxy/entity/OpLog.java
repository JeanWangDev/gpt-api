package com.aipassly.proxy.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * 后台操作日志（谁改了哪条数据，追责用）
 */
@Getter
@Setter
@Entity
@Table(name = "op_log")
public class OpLog extends BaseEntity {

    @Column(length = 64)
    private String operator;

    /** CREATE / UPDATE / DELETE / ASSIGN / LOGIN / IMPORT …（留足长度，避免长动作名截断导致事务回滚） */
    @Column(length = 64)
    private String action;

    @Column(length = 64)
    private String target;

    @Column(length = 1000)
    private String detail;

    @Column(length = 64)
    private String ip;
}
