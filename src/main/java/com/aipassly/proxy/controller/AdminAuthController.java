package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.dto.LoginReq;
import com.aipassly.proxy.dto.LoginResp;
import com.aipassly.proxy.entity.AdminUser;
import com.aipassly.proxy.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 后台登录
 */
@RestController
@RequestMapping("/api/admin/auth")
@RequiredArgsConstructor
public class AdminAuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public ApiResult<LoginResp> login(@Valid @RequestBody LoginReq req) {
        return ApiResult.ok(authService.adminLogin(req));
    }

    @GetMapping("/me")
    public ApiResult<Map<String, Object>> me(Authentication auth) {
        AdminUser admin = authService.currentAdmin(auth.getName());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", admin.getId());
        m.put("username", admin.getUsername());
        m.put("nickname", admin.getNickname());
        m.put("role", admin.getRole());
        m.put("lastLoginAt", admin.getLastLoginAt());
        return ApiResult.ok(m);
    }
}
