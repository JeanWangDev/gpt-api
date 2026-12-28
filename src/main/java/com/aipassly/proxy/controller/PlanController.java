package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.entity.Plan;
import com.aipassly.proxy.service.PlanService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 套餐管理
 */
@RestController
@RequestMapping("/api/admin/plans")
@RequiredArgsConstructor
public class PlanController {

    private final PlanService service;

    @GetMapping
    public ApiResult<List<Plan>> list() {
        return ApiResult.ok(service.list());
    }

    @PostMapping
    public ApiResult<Plan> create(@RequestBody Plan plan) {
        plan.setId(null);
        return ApiResult.ok(service.save(plan));
    }

    @PutMapping("/{id}")
    public ApiResult<Plan> update(@PathVariable Long id, @RequestBody Plan plan) {
        plan.setId(id);
        return ApiResult.ok(service.save(plan));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResult.ok();
    }

    @PostMapping("/{id}/toggle")
    public ApiResult<Plan> toggle(@PathVariable Long id) {
        return ApiResult.ok(service.toggle(id));
    }
}
