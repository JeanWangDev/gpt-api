package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.common.PageResult;
import com.aipassly.proxy.entity.Ticket;
import com.aipassly.proxy.service.TicketService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 后台工单处理
 */
@RestController
@RequestMapping("/api/admin/tickets")
@RequiredArgsConstructor
public class AdminTicketController {

    private final TicketService service;

    @GetMapping
    public ApiResult<PageResult<Ticket>> page(@RequestParam(required = false) String kw,
                                              @RequestParam(required = false) String status,
                                              @RequestParam(required = false) String type,
                                              @RequestParam(defaultValue = "1") int page,
                                              @RequestParam(defaultValue = "10") int size) {
        return ApiResult.ok(PageResult.of(service.page(kw, status, type, page, size)));
    }

    @GetMapping("/summary")
    public ApiResult<Map<String, Object>> summary() {
        return ApiResult.ok(service.summary());
    }

    /** 回复：{reply, resolved} */
    @PostMapping("/{id}/reply")
    public ApiResult<Ticket> reply(@PathVariable Long id,
                                   @RequestBody Map<String, Object> body,
                                   Authentication auth) {
        boolean resolved = Boolean.parseBoolean(String.valueOf(body.get("resolved")));
        return ApiResult.ok(service.reply(id, String.valueOf(body.getOrDefault("reply", "")),
                resolved, auth == null ? "admin" : auth.getName()));
    }

    @PostMapping("/{id}/close")
    public ApiResult<Ticket> close(@PathVariable Long id) {
        return ApiResult.ok(service.close(id));
    }
}
