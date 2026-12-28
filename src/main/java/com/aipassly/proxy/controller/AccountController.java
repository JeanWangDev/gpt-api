package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.common.PageResult;
import com.aipassly.proxy.dto.AccountReq;
import com.aipassly.proxy.entity.AiAccount;
import com.aipassly.proxy.service.AccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 账号池（虚拟账号）管理
 */
@RestController
@RequestMapping("/api/admin/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService service;

    @GetMapping
    public ApiResult<PageResult<AiAccount>> page(@RequestParam(required = false) String kw,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(required = false) String type,
                                                 @RequestParam(required = false) String region,
                                                 @RequestParam(required = false) String category,
                                                 @RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "10") int size) {
        return ApiResult.ok(PageResult.of(service.page(kw, status, type, region, category, page, size)));
    }

    @GetMapping("/{id}")
    public ApiResult<AiAccount> get(@PathVariable Long id) {
        return ApiResult.ok(service.get(id));
    }

    @PostMapping
    public ApiResult<AiAccount> create(@RequestBody AccountReq req) {
        return ApiResult.ok(service.create(req));
    }

    @PutMapping("/{id}")
    public ApiResult<AiAccount> update(@PathVariable Long id, @RequestBody AccountReq req) {
        return ApiResult.ok(service.update(id, req));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResult.ok();
    }

    /** 批量导入：按行 email,password,region,type；category 可选 CHATGPT/GMAIL/OUTLOOK/APPLE_ID */
    @PostMapping("/import")
    public ApiResult<Map<String, Object>> batchImport(@RequestBody Map<String, String> body) {
        int count = service.batchImport(body.get("content"), body.get("category"));
        return ApiResult.ok(Map.of("count", count));
    }

    /** 分配给会员 */
    @PostMapping("/{id}/assign")
    public ApiResult<AiAccount> assign(@PathVariable Long id,
                                       @RequestParam Long memberId,
                                       @RequestParam(required = false) Integer days) {
        return ApiResult.ok(service.assign(id, memberId, days));
    }

    @PostMapping("/{id}/release")
    public ApiResult<AiAccount> release(@PathVariable Long id) {
        return ApiResult.ok(service.release(id));
    }

    @PostMapping("/{id}/check")
    public ApiResult<AiAccount> check(@PathVariable Long id) {
        return ApiResult.ok(service.check(id));
    }

    @PostMapping("/check-all")
    public ApiResult<Map<String, Object>> checkAll() {
        return ApiResult.ok(Map.of("count", service.checkAll()));
    }
}
