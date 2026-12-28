package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.entity.Order;
import com.aipassly.proxy.entity.Subscription;
import com.aipassly.proxy.entity.Ticket;
import com.aipassly.proxy.service.PortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 会员前台接口。全部要求 JWT 里 role=MEMBER，身份从 token 反查，绝不接受前端传 memberId。
 */
@RestController
@RequestMapping("/api/portal")
@RequiredArgsConstructor
public class PortalController {

    private final PortalService service;

    @GetMapping("/me")
    public ApiResult<Map<String, Object>> me() {
        return ApiResult.ok(service.me());
    }

    /* ---------------- 我的凭据 ---------------- */

    @GetMapping("/credentials")
    public ApiResult<List<Map<String, Object>>> credentials() {
        return ApiResult.ok(service.credentials());
    }

    /** 收邮箱验证码 */
    @PostMapping("/credentials/{boxId}/mail-code")
    public ApiResult<Map<String, Object>> mailCode(@PathVariable Long boxId) {
        return ApiResult.ok(service.fetchMailCode(boxId));
    }

    /** 收手机验证码 */
    @PostMapping("/credentials/{boxId}/sms-code")
    public ApiResult<Map<String, Object>> smsCode(@PathVariable Long boxId) {
        return ApiResult.ok(service.fetchSmsCode(boxId));
    }

    /** 自助换号（一次性号收不到码时用） */
    @PostMapping("/credentials/{boxId}/change-number")
    public ApiResult<Map<String, Object>> changeNumber(@PathVariable Long boxId,
                                                       @RequestBody(required = false) Map<String, String> body) {
        String reason = body == null ? null : body.get("reason");
        return ApiResult.ok(service.changeNumber(boxId, reason));
    }

    /** 显示邮箱明文密码 */
    @PostMapping("/credentials/{boxId}/reveal")
    public ApiResult<Map<String, Object>> reveal(@PathVariable Long boxId) {
        return ApiResult.ok(service.reveal(boxId));
    }

    /* ---------------- 我的账号资产（Gmail / Outlook / Apple ID） ---------------- */

    @GetMapping("/assets")
    public ApiResult<List<Map<String, Object>>> assets() {
        return ApiResult.ok(service.myAssets());
    }

    /** 显示账号明文密码 */
    @PostMapping("/assets/{id}/reveal")
    public ApiResult<Map<String, Object>> revealAsset(@PathVariable Long id) {
        return ApiResult.ok(service.revealAsset(id));
    }

    /* ---------------- 订单 ---------------- */

    @GetMapping("/orders")
    public ApiResult<List<Map<String, Object>>> orders() {
        return ApiResult.ok(service.myOrders().stream().map(PortalController::memberView).toList());
    }

    /** 下单：{planCode, payType, targetAccount?}，payType=BALANCE 时余额够就立即完成 */
    @PostMapping("/orders")
    public ApiResult<Map<String, Object>> create(@RequestBody Map<String, String> body) {
        return ApiResult.ok(memberView(service.createOrder(body.get("planCode"), body.get("payType"),
                body.get("targetAccount"), body.get("authToken"))));
    }

    /** 校验客户贴进来的授权（accessToken 或整段 session JSON）是否还能用，不落库 */
    @PostMapping("/verify-auth")
    public ApiResult<Map<String, Object>> verifyAuth(@RequestBody Map<String, String> body) {
        return ApiResult.ok(service.verifyAuth(body.get("authToken")));
    }

    @PostMapping("/orders/{id}/pay")
    public ApiResult<Map<String, Object>> pay(@PathVariable Long id) {
        return ApiResult.ok(memberView(service.payOrder(id)));
    }

    @PostMapping("/orders/{id}/cancel")
    public ApiResult<Void> cancel(@PathVariable Long id) {
        service.cancelOrder(id);
        return ApiResult.ok();
    }

    /* ---------------- 余额与订阅 ---------------- */

    @GetMapping("/wallet")
    public ApiResult<Map<String, Object>> wallet() {
        return ApiResult.ok(service.wallet());
    }

    @GetMapping("/subscriptions")
    public ApiResult<List<Subscription>> subscriptions() {
        return ApiResult.ok(service.mySubscriptions());
    }

    /* ---------------- 工单 ---------------- */

    @GetMapping("/tickets")
    public ApiResult<List<Ticket>> tickets() {
        return ApiResult.ok(service.myTickets());
    }

    @PostMapping("/tickets")
    public ApiResult<Ticket> submit(@RequestBody Map<String, Object> body) {
        return ApiResult.ok(service.submitTicket(body));
    }

    /** 会员确认是否解决：{satisfied:true} */
    @PostMapping("/tickets/{id}/rate")
    public ApiResult<Ticket> rate(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return ApiResult.ok(service.rateTicket(id, Boolean.parseBoolean(String.valueOf(body.get("satisfied")))));
    }

    /**
     * 会员可见的订单视图：只给会员该看的字段。
     * 成本 cost、内部交易号 tradeNo、上游渠道/单号、会员邮箱等一律不下发，
     * 否则任何人打开开发者工具就能看到我们的进货价。
     */
    private static Map<String, Object> memberView(Order o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", o.getId());
        m.put("orderNo", o.getOrderNo());
        m.put("planName", o.getPlanName());
        m.put("amount", o.getAmount());
        m.put("payType", o.getPayType());
        m.put("category", o.getCategory());
        m.put("targetAccount", o.getTargetAccount());
        m.put("authStatus", o.getAuthStatus());
        m.put("authPlanType", o.getAuthPlanType());
        m.put("authAt", o.getAuthAt());
        m.put("topupAt", o.getTopupAt());
        m.put("topupEndAt", o.getTopupEndAt());
        m.put("fulfillStatus", o.getFulfillStatus());
        m.put("fulfillNote", o.getFulfillNote());
        m.put("status", o.getStatus());
        m.put("createdAt", o.getCreatedAt());
        m.put("paidAt", o.getPaidAt());
        m.put("refundAt", o.getRefundAt());
        m.put("remark", o.getRemark());
        return m;
    }
}
