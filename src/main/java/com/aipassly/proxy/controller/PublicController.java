package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.dto.LoginReq;
import com.aipassly.proxy.dto.LoginResp;
import com.aipassly.proxy.entity.Plan;
import com.aipassly.proxy.service.AuthService;
import com.aipassly.proxy.service.PlanService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 前台开放接口（会员注册/登录、套餐列表）
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class PublicController {

    private final AuthService authService;
    private final PlanService planService;

    @PostMapping("/login")
    public ApiResult<LoginResp> login(@Valid @RequestBody LoginReq req) {
        return ApiResult.ok(authService.memberLogin(req));
    }

    @PostMapping("/register")
    public ApiResult<Void> register(@RequestBody Map<String, String> body) {
        authService.memberRegister(body.get("email"), body.get("password"), body.get("nickname"));
        return ApiResult.ok();
    }

    @GetMapping("/plans")
    public ApiResult<List<Map<String, Object>>> plans() {
        return ApiResult.ok(planService.list().stream()
                .filter(p -> "ON".equals(p.getStatus()))
                .map(PublicController::memberView)
                .toList());
    }

    /** 会员可见的套餐视图：价格、卖点、权益都给，成本 cost 与供应商 SKU 一律不下发 */
    private static Map<String, Object> memberView(Plan p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("name", p.getName());
        m.put("code", p.getCode());
        m.put("type", p.getType());
        m.put("product", p.getProduct());
        m.put("accountMode", p.getAccountMode());
        m.put("category", p.getCategory());
        m.put("fulfillMode", p.getFulfillMode());
        m.put("price", p.getPrice());
        m.put("days", p.getDays());
        m.put("concurrent", p.getConcurrent());
        m.put("tokenQuota", p.getTokenQuota());
        m.put("dailyLimit", p.getDailyLimit());
        m.put("description", p.getDescription());
        m.put("tagline", p.getTagline());
        m.put("features", p.getFeatures());
        m.put("officialUsd", p.getOfficialUsd());
        return m;
    }
}
