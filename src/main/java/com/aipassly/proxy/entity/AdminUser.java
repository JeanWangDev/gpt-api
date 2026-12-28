package com.aipassly.proxy.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 后台管理员
 */
@Getter
@Setter
@Entity
@Table(name = "admin_user")
public class AdminUser extends BaseEntity {

    @Column(nullable = false, unique = true, length = 64)
    private String username;

    @JsonIgnore
    @Column(nullable = false, length = 128)
    private String password;

    @Column(length = 64)
    private String nickname;

    /** SUPER / OPERATOR / VIEWER */
    @Column(nullable = false, length = 32)
    private String role = "SUPER";

    /** 1 启用 0 禁用 */
    @Column(nullable = false)
    private Integer status = 1;

    private LocalDateTime lastLoginAt;
}
