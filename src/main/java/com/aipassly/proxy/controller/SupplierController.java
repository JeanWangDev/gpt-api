package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.common.PageResult;
import com.aipassly.proxy.entity.PurchaseOrder;
import com.aipassly.proxy.entity.Supplier;
import com.aipassly.proxy.service.SupplierService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 供应商与采购（号小二等上游货源）
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class SupplierController {

    private final SupplierService service;

    /* ---------------- 供应商 ---------------- */

    @GetMapping("/suppliers")
    public ApiResult<List<Supplier>> suppliers() {
        return ApiResult.ok(service.suppliers());
    }

    @PostMapping("/suppliers")
    public ApiResult<Supplier> saveSupplier(@RequestBody Supplier req) {
        return ApiResult.ok(service.saveSupplier(req));
    }

    @DeleteMapping("/suppliers/{id}")
    public ApiResult<Void> deleteSupplier(@PathVariable Long id) {
        service.deleteSupplier(id);
        return ApiResult.ok();
    }

    /** 供应商余额充值/抵扣：{delta} 正数充值，负数扣款 */
    @PostMapping("/suppliers/{id}/balance")
    public ApiResult<Supplier> topup(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        BigDecimal delta = new BigDecimal(String.valueOf(body.getOrDefault("delta", "0")));
        return ApiResult.ok(service.topupBalance(id, delta));
    }

    /* ---------------- 采购单 ---------------- */

    @GetMapping("/purchase-orders")
    public ApiResult<PageResult<PurchaseOrder>> purchasePage(@RequestParam(required = false) String status,
                                                             @RequestParam(required = false) String category,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "10") int size) {
        return ApiResult.ok(PageResult.of(service.pagePurchase(status, category, page, size)));
    }

    @PostMapping("/purchase-orders")
    public ApiResult<PurchaseOrder> createPurchase(@RequestBody PurchaseOrder req) {
        return ApiResult.ok(service.createPurchase(req));
    }

    /** 到货入库：{text:"邮箱,密码\n邮箱,密码"} */
    @PostMapping("/purchase-orders/{id}/receive")
    public ApiResult<Map<String, Object>> receive(@PathVariable Long id, @RequestBody Map<String, String> body) {
        return ApiResult.ok(service.receive(id, body.get("text")));
    }

    @PostMapping("/purchase-orders/{id}/cancel")
    public ApiResult<PurchaseOrder> cancel(@PathVariable Long id) {
        return ApiResult.ok(service.cancelPurchase(id));
    }
}
