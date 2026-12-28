package com.aipassly.proxy.service.sms;

import java.math.BigDecimal;

/**
 * 供应商的「国家 / 服务」报价，用于后台拉号时选国家并预估成本。
 *
 * @param country 供应商侧国家代码（5sim 是小写 slug：russia / indonesia）
 * @param name    中文名（供应商没给就回落成代码）
 * @param price   单号价格（原币，5sim 是卢布）
 * @param cny     折人民币后的大致成本，price-to-cny 未配置时为 0
 * @param count   当前可售数量，0 表示暂时没货
 */
public record SmsCountryOffer(String country, String name, BigDecimal price, BigDecimal cny, int count) {
}
