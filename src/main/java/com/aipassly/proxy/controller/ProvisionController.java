package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.entity.EmailBox;
import com.aipassly.proxy.service.ProvisionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 交付：把邮箱 + 号码组装成凭据包绑给会员。
 * 会员端自助领取以后会复用同一套 service，只是入口换成会员自己的 token。
 */
@RestController
@RequestMapping("/api/admin/provision")
@RequiredArgsConstructor
public class ProvisionController {

    private final ProvisionService service;

    /** 自动交付：{memberId, orderId, rentDays} */
    @PostMapping("/auto")
    public ApiResult<Map<String, Object>> auto(@RequestBody Map<String, Object> body) {
        Long memberId = Long.valueOf(String.valueOf(body.get("memberId")));
        Long orderId = body.get("orderId") == null ? null : Long.valueOf(String.valueOf(body.get("orderId")));
        int rentDays = body.get("rentDays") == null ? 0 : Integer.parseInt(String.valueOf(body.get("rentDays")));
        return ApiResult.ok(service.autoAssign(memberId, orderId, rentDays));
    }

    /** 补发：给已支付但没交付的订单补一份凭据 */
    @PostMapping("/order/{orderId}")
    public ApiResult<Map<String, Object>> deliverOrder(@PathVariable Long orderId) {
        return ApiResult.ok(service.deliverByOrderId(orderId));
    }

    /** 指定邮箱 + 号码交付：{emailBoxId, smsNumberId, memberId, orderId} */
    @PostMapping("/manual")
    public ApiResult<Map<String, Object>> manual(@RequestBody Map<String, Object> body) {
        return ApiResult.ok(service.manualAssign(
                Long.valueOf(String.valueOf(body.get("emailBoxId"))),
                Long.valueOf(String.valueOf(body.get("smsNumberId"))),
                Long.valueOf(String.valueOf(body.get("memberId"))),
                body.get("orderId") == null ? null : Long.valueOf(String.valueOf(body.get("orderId")))));
    }

    /** 换号：{emailBoxId, newNumberId} */
    @PostMapping("/rebind")
    public ApiResult<Map<String, Object>> rebind(@RequestBody Map<String, Object> body) {
        return ApiResult.ok(service.rebindNumber(
                Long.valueOf(String.valueOf(body.get("emailBoxId"))),
                Long.valueOf(String.valueOf(body.get("newNumberId")))));
    }

    /** 某会员名下的凭据 */
    @GetMapping("/member/{memberId}")
    public ApiResult<List<EmailBox>> ofMember(@PathVariable Long memberId) {
        return ApiResult.ok(service.myBoxes(memberId));
    }
}
