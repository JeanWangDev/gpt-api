package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.common.PageResult;
import com.aipassly.proxy.dto.MemberReq;
import com.aipassly.proxy.entity.MemberUser;
import com.aipassly.proxy.entity.WalletLog;
import com.aipassly.proxy.service.MemberService;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 会员管理
 */
@RestController
@RequestMapping("/api/admin/members")
@RequiredArgsConstructor
public class MemberController {

    private final MemberService service;

    @GetMapping
    public ApiResult<PageResult<MemberUser>> page(@RequestParam(required = false) String kw,
                                                  @RequestParam(required = false) String status,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "10") int size) {
        return ApiResult.ok(PageResult.of(service.page(kw, status, page, size)));
    }

    @GetMapping("/{id}")
    public ApiResult<MemberUser> get(@PathVariable Long id) {
        return ApiResult.ok(service.get(id));
    }

    @GetMapping("/{id}/wallet")
    public ApiResult<List<WalletLog>> wallet(@PathVariable Long id) {
        return ApiResult.ok(service.walletLogs(id));
    }

    @PostMapping
    public ApiResult<MemberUser> create(@RequestBody MemberReq req) {
        return ApiResult.ok(service.create(req));
    }

    @PutMapping("/{id}")
    public ApiResult<MemberUser> update(@PathVariable Long id, @RequestBody MemberReq req) {
        return ApiResult.ok(service.update(id, req));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResult.ok();
    }

    /** 手工调账 */
    @PostMapping("/{id}/balance")
    public ApiResult<MemberUser> adjust(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        BigDecimal amount = new BigDecimal(String.valueOf(body.getOrDefault("amount", "0")));
        String remark = String.valueOf(body.getOrDefault("remark", "手工调账"));
        String type = body.get("type") == null ? null : String.valueOf(body.get("type"));
        return ApiResult.ok(service.adjustBalance(id, amount, remark, type));
    }
}
