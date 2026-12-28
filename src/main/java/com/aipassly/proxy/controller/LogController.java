package com.aipassly.proxy.controller;

import com.aipassly.proxy.common.ApiResult;
import com.aipassly.proxy.common.PageResult;
import com.aipassly.proxy.entity.OpLog;
import com.aipassly.proxy.service.OpLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 日志中心。
 * 中转砍掉后只剩操作日志：谁在什么时候改了哪条数据、从哪个 IP 来的。
 * 交付相关的关键动作（PROVISION / REBIND / FETCH_CODE / PULL / RENT）都写这里。
 */
@RestController
@RequestMapping("/api/admin/logs")
@RequiredArgsConstructor
public class LogController {

    private final OpLogService opLogService;

    @GetMapping("/op")
    public ApiResult<PageResult<OpLog>> op(@RequestParam(required = false) String kw,
                                            @RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "10") int size) {
        return ApiResult.ok(PageResult.of(opLogService.page(kw, page, size)));
    }
}
