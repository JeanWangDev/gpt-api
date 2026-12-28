package com.aipassly.proxy.dto;

/**
 * 登录返回
 */
public record LoginResp(String token, Long id, String username, String nickname, String role) {
}
