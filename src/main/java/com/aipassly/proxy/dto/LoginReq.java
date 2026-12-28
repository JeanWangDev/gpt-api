package com.aipassly.proxy.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 登录入参（后台 / 前台共用）
 */
public record LoginReq(@NotBlank String username, @NotBlank String password) {
}
