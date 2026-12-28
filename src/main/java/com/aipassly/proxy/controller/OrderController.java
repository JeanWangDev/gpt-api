package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.common.PageResult;
import com.aipassly.proxy.entity.Order;
import com.aipassly.proxy.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 订单管理
 */
@RestController
@RequestMapping("/api/admin/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService service;

    @GetMapping
    public ApiResult<PageResult<Order>> page(@RequestParam(required = false) String kw,
                                             @RequestParam(required = false) String status,
                                             @RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "10") int size) {
        return ApiResult.ok(PageResult.of(service.page(kw, status, page, size)));
    }

    @GetMapping("/{id}")
    public ApiResult<Order> get(@PathVariable Long id) {
        return ApiResult.ok(service.get(id));
    }

    /** 确认收款（余额支付会自动扣，其他支付方式走这里） */
    @PostMapping("/{id}/pay")
    public ApiResult<Order> pay(@PathVariable Long id,
                                @RequestBody(required = false) Map<String, String> body) {
        String tradeNo = body == null ? null : body.get("tradeNo");
        if (tradeNo != null && !tradeNo.isBlank()) {
            return ApiResult.ok(service.markPaid(id, tradeNo));
        }
        return ApiResult.ok(service.pay(id));
    }

    @PostMapping("/{id}/refund")
    public ApiResult<Order> refund(@PathVariable Long id,
                                   @RequestBody(required = false) Map<String, String> body) {
        String remark = body == null ? null : body.get("remark");
        return ApiResult.ok(service.refund(id, remark));
    }

    @PostMapping("/{id}/cancel")
    public ApiResult<Void> cancel(@PathVariable Long id) {
        service.cancel(id);
        return ApiResult.ok();
    }

    /** 代充完成：{cost, note, supplier, upstreamOrderNo, endAt}，上游充好且账号确认开通后调用 */
    @PostMapping("/{id}/complete-topup")
    public ApiResult<Order> completeTopup(@PathVariable Long id,
                                          @RequestBody(required = false) Map<String, String> body) {
        java.math.BigDecimal cost = null;
        String note = null;
        String supplier = null;
        String upstreamOrderNo = null;
        java.time.LocalDateTime endAt = null;
        if (body != null) {
            if (body.get("cost") != null && !body.get("cost").isBlank()) {
                cost = new java.math.BigDecimal(body.get("cost"));
            }
            note = body.get("note");
            supplier = body.get("supplier");
            upstreamOrderNo = body.get("upstreamOrderNo");
            if (body.get("endAt") != null && !body.get("endAt").isBlank()) {
                try {
                    endAt = java.time.LocalDate.parse(body.get("endAt")).atTime(23, 59, 59);
                } catch (Exception ignored) {
                }
            }
        }
        return ApiResult.ok(service.completeTopup(id, cost, note, supplier, upstreamOrderNo, endAt));
    }

    /** 取这单的代充授权凭据（明文），运营复制给上游用；每次查看留痕 */
    @PostMapping("/{id}/reveal-auth")
    public ApiResult<java.util.Map<String, Object>> revealAuth(@PathVariable Long id) {
        return ApiResult.ok(service.revealAuth(id));
    }

    /** 重新校验授权是否还有效（客户可能中途「登出所有设备」把 token 作废） */
    @PostMapping("/{id}/recheck-auth")
    public ApiResult<java.util.Map<String, Object>> recheckAuth(@PathVariable Long id) {
        return ApiResult.ok(service.recheckAuth(id));
    }

    /** 到货补发（库存类订单缺货时手动触发） */
    @PostMapping("/{id}/redeliver")
    public ApiResult<Order> redeliver(@PathVariable Long id) {
        return ApiResult.ok(service.redeliver(id));
    }
}
