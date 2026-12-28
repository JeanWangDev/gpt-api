package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.common.PageResult;
import com.aipassly.proxy.entity.SmsNumber;
import com.aipassly.proxy.service.SmsNumberService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 号码库存：拉号、查码、取消退款
 */
@RestController
@RequestMapping("/api/admin/sms-numbers")
@RequiredArgsConstructor
public class SmsNumberController {

    private final SmsNumberService service;

    @GetMapping
    public ApiResult<PageResult<SmsNumber>> page(@RequestParam(required = false) String kw,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(required = false) String type,
                                                 @RequestParam(required = false) String provider,
                                                 @RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "10") int size) {
        return ApiResult.ok(PageResult.of(service.page(kw, status, type, provider, page, size)));
    }

    @GetMapping("/summary")
    public ApiResult<Map<String, Object>> summary() {
        return ApiResult.ok(service.summary());
    }

    @GetMapping("/providers")
    public ApiResult<List<String>> providers() {
        return ApiResult.ok(service.providers());
    }

    /** 拉一次性号：{provider, product, country, count} */
    @GetMapping("/catalog")
    public ApiResult<Object> catalog(@RequestParam(required = false) String provider,
                                     @RequestParam(required = false) String product) {
        return ApiResult.ok(service.catalog(provider, product));
    }

    @GetMapping("/profile")
    public ApiResult<Map<String, Object>> profile(@RequestParam(required = false) String provider) {
        return ApiResult.ok(service.profile(provider));
    }

    @PostMapping("/pull")
    public ApiResult<Map<String, Object>> pull(@RequestBody Map<String, Object> body) {
        return ApiResult.ok(service.pullOnce(
                str(body.get("provider")),
                str(body.get("product")),
                str(body.get("country")),
                str(body.get("operator")),
                num(body.get("count"), 1)));
    }

    /** 租长期号：{provider, product, country, days, count} */
    @PostMapping("/rent")
    public ApiResult<Map<String, Object>> rent(@RequestBody Map<String, Object> body) {
        return ApiResult.ok(service.rent(
                str(body.get("provider")),
                str(body.get("product")),
                str(body.get("country")),
                str(body.get("operator")),
                num(body.get("days"), 30),
                num(body.get("count"), 1)));
    }

    /** 查码（前端轮询） */
    @PostMapping("/{id}/poll")
    public ApiResult<Map<String, Object>> poll(@PathVariable Long id) {
        return ApiResult.ok(service.poll(id));
    }

    /** 取消并退款 */
    @PostMapping("/{id}/cancel")
    public ApiResult<SmsNumber> cancel(@PathVariable Long id) {
        return ApiResult.ok(service.cancel(id));
    }

    /**
     * 续租同一个号码：{days}
     * 月付到期前续 30 天 = 原地延长，号码 id 不变、邮箱绑定不动、会员无感。
     */
    @PostMapping("/{id}/renew")
    public ApiResult<SmsNumber> renew(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        int days = body == null ? 30 : num(body.get("days"), 30);
        return ApiResult.ok(service.renew(id, days));
    }

    /** 即将到期的租用号（默认 3 天内），前端用来提示"续租还是换号" */
    @GetMapping("/expiring")
    public ApiResult<List<SmsNumber>> expiring(@RequestParam(defaultValue = "3") int days) {
        return ApiResult.ok(service.expiring(days));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResult.ok();
    }

    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private int num(Object v, int def) {
        if (v == null) {
            return def;
        }
        try {
            return (int) Double.parseDouble(String.valueOf(v));
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
