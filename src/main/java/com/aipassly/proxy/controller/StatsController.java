package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.service.StatsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 数据看板：库存 / 交付 / 交易 三套口径
 */
@RestController
@RequestMapping("/api/admin/stats")
@RequiredArgsConstructor
public class StatsController {

    private final StatsService service;

    @GetMapping("/overview")
    public ApiResult<Map<String, Object>> overview() {
        return ApiResult.ok(service.overview());
    }

    @GetMapping("/trend")
    public ApiResult<List<Map<String, Object>>> trend(@RequestParam(defaultValue = "14") int days) {
        return ApiResult.ok(service.trend(days));
    }

    @GetMapping("/plan-rank")
    public ApiResult<List<Map<String, Object>>> planRank(@RequestParam(defaultValue = "7") int days) {
        return ApiResult.ok(service.planRank(days));
    }

    @GetMapping("/domain-load")
    public ApiResult<List<Map<String, Object>>> domainLoad() {
        return ApiResult.ok(service.domainLoad());
    }

    @GetMapping("/number-supply")
    public ApiResult<List<Map<String, Object>>> numberSupply() {
        return ApiResult.ok(service.numberSupply());
    }
}
