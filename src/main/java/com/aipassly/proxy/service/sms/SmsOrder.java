package com.aipassly.proxy.service.sms;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 供应商返回的号单。cancel / 查码都靠 providerOrderId。
 *
 * @param providerOrderId 供应商侧订单号
 * @param phone           号码（E.164，带国家码）
 * @param cost            折算后的成本（人民币）
 * @param expireAt        供应商侧的失效时间；一次性号通常 5–30 分钟
 */
public record SmsOrder(String providerOrderId, String phone, BigDecimal cost, LocalDateTime expireAt) {
}
