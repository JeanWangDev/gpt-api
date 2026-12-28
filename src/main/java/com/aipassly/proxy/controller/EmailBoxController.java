package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.common.PageResult;
import com.aipassly.proxy.entity.EmailBox;
import com.aipassly.proxy.entity.EmailDomain;
import com.aipassly.proxy.service.EmailBoxService;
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
 * 邮箱库存：域名管理 + 地址生成 + 取验证码
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class EmailBoxController {

    private final EmailBoxService service;

    /* ---------------- 域名 ---------------- */

    @GetMapping("/email-domains")
    public ApiResult<List<EmailDomain>> domains(@RequestParam(required = false) String kw,
                                                @RequestParam(required = false) String status) {
        return ApiResult.ok(service.domains(kw, status));
    }

    @PostMapping("/email-domains")
    public ApiResult<EmailDomain> saveDomain(@RequestBody EmailDomain req) {
        return ApiResult.ok(service.saveDomain(req));
    }

    @DeleteMapping("/email-domains/{id}")
    public ApiResult<Void> deleteDomain(@PathVariable Long id) {
        service.deleteDomain(id);
        return ApiResult.ok();
    }

    /* ---------------- 地址 ---------------- */

    @GetMapping("/email-boxes")
    public ApiResult<PageResult<EmailBox>> page(@RequestParam(required = false) String kw,
                                                @RequestParam(required = false) String status,
                                                @RequestParam(required = false) Long domainId,
                                                @RequestParam(defaultValue = "1") int page,
                                                @RequestParam(defaultValue = "10") int size) {
        return ApiResult.ok(PageResult.of(service.page(kw, status, domainId, page, size)));
    }

    /** 批量生成：domainId 传空则自动挑域名 */
    @PostMapping("/email-boxes/generate")
    public ApiResult<Map<String, Object>> generate(@RequestBody Map<String, Object> body) {
        Long domainId = body.get("domainId") == null ? null : Long.valueOf(String.valueOf(body.get("domainId")));
        int count = body.get("count") == null ? 10 : Integer.parseInt(String.valueOf(body.get("count")));
        return ApiResult.ok(Map.of("count", service.generate(domainId, count)));
    }

    /** 批量导入外部成品邮箱：粘贴 `邮箱,密码` 一行一个 */
    @PostMapping("/email-boxes/import")
    public ApiResult<Map<String, Object>> importBoxes(@RequestBody Map<String, Object> body) {
        Object text = body.get("text");
        return ApiResult.ok(service.importBoxes(text == null ? "" : text.toString()));
    }

    @DeleteMapping("/email-boxes/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        service.deleteBox(id);
        return ApiResult.ok();
    }

    /** 回收：backToStock=true 回库存，false 作废 */
    @PostMapping("/email-boxes/{id}/recycle")
    public ApiResult<EmailBox> recycle(@PathVariable Long id,
                                       @RequestParam(defaultValue = "true") boolean backToStock) {
        return ApiResult.ok(service.recycle(id, backToStock));
    }

    /** 取验证码：IMAP 扫最近邮件，抽码返回 */
    @PostMapping("/email-boxes/{id}/code")
    public ApiResult<Map<String, Object>> code(@PathVariable Long id) {
        return ApiResult.ok(service.fetchCode(id));
    }

    /** 查看明文凭据（后台留痕） */
    @PostMapping("/email-boxes/{id}/reveal")
    public ApiResult<Map<String, Object>> reveal(@PathVariable Long id) {
        return ApiResult.ok(service.reveal(id));
    }

    @GetMapping("/email-boxes/summary")
    public ApiResult<Map<String, Object>> summary() {
        return ApiResult.ok(service.summary());
    }
}
