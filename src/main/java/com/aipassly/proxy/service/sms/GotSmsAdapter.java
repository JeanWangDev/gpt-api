package com.aipassly.proxy.service.sms;

import com.aipassly.proxy.common.BizException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

/**
 * GotSMS 长期租号适配（真实物理 SIM，非 VoIP）。
 *
 * 为什么长期档必须用它：虚拟号池回收后会重新上架，会员三个月后换手机收二次验证码时，
 * 码会发到别人手机上。物理卡 / 私有号才能扛住"换设备、异地登录"。
 *
 * ⚠️ 接口路径与字段是按 GotSMS / Get-SMS 系公开契约写的，拿到 GotSMS 后台文档后
 * 需要核对 app.sms.gotsms.* 里的三个 path 与字段名，改配置即可，不用动业务代码。
 */
@Slf4j
@Component
public class GotSmsAdapter implements SmsProviderAdapter {

    private final String baseUrl;
    private final String apiKey;
    private final String pathGetNumber;
    private final String pathGetCode;
    private final String pathCancel;
    /** 续租同一个号码的接口路径；不支持就留空，调用时会明确报错 */
    private final String pathRenew;
    /** 供应商计价单位 → 人民币 换算系数，按实际账单校准 */
    private final BigDecimal priceToCny;
    private final ObjectMapper json = new ObjectMapper();
    private final RestClient http;

    public GotSmsAdapter(@Value("${app.sms.gotsms.base-url:https://api.gotsms.org}") String baseUrl,
                         @Value("${app.sms.gotsms.api-key:}") String apiKey,
                         @Value("${app.sms.gotsms.path-get-number:/api/get-number}") String pathGetNumber,
                         @Value("${app.sms.gotsms.path-get-code:/api/get-code}") String pathGetCode,
                         @Value("${app.sms.gotsms.path-cancel:/api/cancel}") String pathCancel,
                         @Value("${app.sms.gotsms.path-renew:/api/renew}") String pathRenew,
                         @Value("${app.sms.gotsms.price-to-cny:7.2}") BigDecimal priceToCny) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.apiKey = apiKey;
        this.pathGetNumber = pathGetNumber;
        this.pathGetCode = pathGetCode;
        this.pathCancel = pathCancel;
        this.pathRenew = pathRenew;
        this.priceToCny = priceToCny;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(8000);
        f.setReadTimeout(20000);
        this.http = RestClient.builder().requestFactory(f).build();
    }

    @Override
    public String provider() {
        return "GOTSMS";
    }

    @Override
    public SmsOrder buyOnce(String product, String country, String operator) {
        // 一次性也走取号接口，租期按最短 1 天；GotSMS 的一次性档位可用 days=0 表达
        return requestNumber(product, country, 0);
    }

    @Override
    public SmsOrder rent(String product, String country, int days) {
        return requestNumber(product, country, Math.max(days, 1));
    }

    /**
     * 续租同一个号码。
     *
     * GotSMS 的租期档位是 1 天 / 3 天 / 7 天 / 14 天 / 1、3、6 月 / 1 年，
     * 续租本质是把 order 的 end_time 往后推，不会换号。
     *
     * ⚠️ path 与字段名要和 GotSMS 后台文档对齐；如果它只支持"后台点延长"没有 API，
     * 就把 app.sms.gotsms.path-renew 留空，系统会明确报"不支持续租"，走换号流程兜底。
     */
    @Override
    public SmsOrder renew(String providerOrderId, int extraDays) {
        requireKey();
        if (pathRenew == null || pathRenew.isBlank()) {
            throw new BizException("GotSMS 未配置续租接口（app.sms.gotsms.path-renew），请走换号流程");
        }
        Map<String, Object> body = new HashMap<>();
        body.put("api_key", apiKey);
        body.put("order_id", providerOrderId);
        body.put("days", extraDays);
        JsonNode res = post(pathRenew, body);
        JsonNode data = res.has("data") ? res.path("data") : res;

        LocalDateTime expireAt;
        if (data.hasNonNull("end_time_timestamp")) {
            expireAt = LocalDateTime.ofInstant(
                    Instant.ofEpochSecond(data.path("end_time_timestamp").asLong()), ZoneId.systemDefault());
        } else {
            expireAt = LocalDateTime.now().plusDays(extraDays);
        }
        BigDecimal cost = BigDecimal.ZERO;
        if (data.hasNonNull("price")) {
            cost = data.path("price").decimalValue().multiply(priceToCny);
        }
        // phone 传 null：让业务层跳过"是否同一号码"的校验（供应商续租不会改号）
        String phone = data.hasNonNull("phone") ? data.path("phone").asText() : null;
        return new SmsOrder(providerOrderId, phone, cost, expireAt);
    }

    private SmsOrder requestNumber(String product, String country, int days) {
        requireKey();
        Map<String, Object> body = new HashMap<>();
        body.put("api_key", apiKey);
        body.put("service", product);
        body.put("country", country == null || country.isBlank() ? "us" : country);
        body.put("days", days);
        JsonNode res = post(pathGetNumber, body);
        JsonNode data = res.has("data") ? res.path("data") : res;

        String orderId = data.path("order_id").asText(null);
        String phone = data.path("phone").asText(null);
        if (orderId == null || phone == null) {
            throw new BizException("GotSMS 取号失败：" + res.toString());
        }
        LocalDateTime expireAt;
        if (data.hasNonNull("end_time_timestamp")) {
            expireAt = LocalDateTime.ofInstant(
                    Instant.ofEpochSecond(data.path("end_time_timestamp").asLong()), ZoneId.systemDefault());
        } else {
            expireAt = LocalDateTime.now().plusDays(Math.max(days, 1));
        }
        BigDecimal cost = BigDecimal.ZERO;
        if (data.hasNonNull("price")) {
            cost = data.path("price").decimalValue().multiply(priceToCny);
        }
        return new SmsOrder(orderId, phone, cost, expireAt);
    }

    @Override
    public String pollCode(String providerOrderId) {
        requireKey();
        Map<String, Object> body = new HashMap<>();
        body.put("api_key", apiKey);
        body.put("order_id", providerOrderId);
        JsonNode res = post(pathGetCode, body);
        JsonNode data = res.has("data") ? res.path("data") : res;
        // 有的实现返回 code 字段，有的返回整条 sms 文本，这里都兜一下
        String code = data.path("code").asText("");
        if (code.isBlank()) {
            code = data.path("sms").asText("");
        }
        if (code.isBlank()) {
            return null;
        }
        // 从短信正文里抠 4–8 位数字
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b(\\d{4,8})\\b").matcher(code);
        return m.find() ? m.group(1) : null;
    }

    @Override
    public void cancel(String providerOrderId) {
        requireKey();
        try {
            Map<String, Object> body = new HashMap<>();
            body.put("api_key", apiKey);
            body.put("order_id", providerOrderId);
            post(pathCancel, body);
        } catch (Exception e) {
            // 租用号到期不退款，属于正常情况，不阻断批量任务
            log.warn("GotSMS 取消订单 {} 失败：{}", providerOrderId, e.getMessage());
        }
    }

    private JsonNode post(String path, Map<String, Object> body) {
        try {
            String res = http.post()
                    .uri(baseUrl + path)
                    .header("Content-Type", "application/json")
                    .body(body)
                    .retrieve()
                    .body(String.class);
            return json.readTree(res == null ? "{}" : res);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("GotSMS 接口异常：" + e.getMessage());
        }
    }

    private void requireKey() {
        if (apiKey == null || apiKey.isBlank()) {
            throw new BizException("未配置 GotSMS API Key（app.sms.gotsms.api-key）");
        }
    }
}
