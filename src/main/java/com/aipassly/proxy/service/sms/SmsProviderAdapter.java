package com.aipassly.proxy.service.sms;

import com.aipassly.proxy.common.BizException;

import java.util.List;
import java.util.Map;

/**
 * 号码供应商适配层。
 * 每家接码平台的接口语义、字段、错误码都不一样，业务层只认这一个接口，
 * 换供应商时只新增一个实现类，不动库存与订单逻辑。
 */
public interface SmsProviderAdapter {

    /** 供应商标识，对应 SmsNumber.provider：MOCK / FIVESIM / GOTSMS */
    String provider();

    /**
     * 一次性激活：买一个只用于本次注册收码的号。
     * 拉不到号必须抛异常，不要返回 null，避免库存里出现空号。
     */
    SmsOrder buyOnce(String product, String country, String operator);

    /**
     * 长期租用：买一个可以多次收码的号（物理卡 / 私有号）。
     * 只做一次性的供应商（如 5sim）在这里直接抛不支持。
     */
    SmsOrder rent(String product, String country, int days);

    /**
     * 查码。还没收到返回 null（业务层视为"等待中"，前端轮询即可）。
     */
    String pollCode(String providerOrderId);

    /**
     * 取消订单并退款。必须幂等：超时任务和人工点取消可能同时触发。
     */
    void cancel(String providerOrderId);

    /**
     * 续租同一个号码：把当前号码的到期时间往后推 extraDays 天。
     * 只做一次性号源的供应商（如 5sim）在这里直接报不支持，业务层会提示换号。
     */
    default SmsOrder renew(String providerOrderId, int extraDays) {
        throw new BizException("供应商 " + provider() + " 不支持续租同一号码，请换号");
    }

    /**
     * 可用国家 + 报价。后台选国家靠它，供应商没实现就返回空列表（前端回落成手填国家码）。
     */
    default List<SmsCountryOffer> catalog(String product) {
        return List.of();
    }

    /**
     * 账户状态：余额、是否配好 key。后台用它显示"这家真接通了没有"。
     */
    default Map<String, Object> profile() {
        return Map.of("provider", provider(), "ready", false, "note", "该供应商未提供账户信息查询");
    }
}
