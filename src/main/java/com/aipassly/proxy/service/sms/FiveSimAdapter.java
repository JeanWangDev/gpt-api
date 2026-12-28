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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 5sim 一次性激活适配。
 *
 * 官方接口（v1，Bearer JWT）：
 *   买号  GET {base}/user/buy/activation/{country}/{operator}/{product}
 *   查码  GET {base}/user/check/{id}
 *   取消  GET {base}/user/cancel/{id}       ← 收不到码退款靠它
 *
 * 关键规则：号码只用来收选定服务的短信；收不到可以取消退款，但滥用会被限流。
 * 5sim 只做一次性激活，长期租用走 {@link GotSmsAdapter}。
 */
@Slf4j
@Component
public class FiveSimAdapter implements SmsProviderAdapter {

    private final String baseUrl;
    private final String apiKey;
    private final String defaultOperator;
    /** 供应商计价单位 → 人民币 的换算系数，按实际账单校准，默认 0 表示不折算 */
    private final BigDecimal priceToCny;
    private final ObjectMapper json = new ObjectMapper();
    private final RestClient http;

    public FiveSimAdapter(@Value("${app.sms.fivesim.base-url:https://5sim.net/v1}") String baseUrl,
                          @Value("${app.sms.fivesim.api-key:}") String apiKey,
                          @Value("${app.sms.fivesim.operator:any}") String defaultOperator,
                          @Value("${app.sms.fivesim.price-to-cny:0}") BigDecimal priceToCny) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.apiKey = apiKey;
        this.defaultOperator = defaultOperator;
        this.priceToCny = priceToCny;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(8000);
        f.setReadTimeout(15000);
        this.http = RestClient.builder().requestFactory(f).build();
    }

    @Override
    public String provider() {
        return "FIVESIM";
    }

    @Override
    public SmsOrder buyOnce(String product, String country, String operator) {
        requireKey();
        String op = operator == null || operator.isBlank() ? defaultOperator : operator;
        // operator=any 时 5sim 会随机给一个运营商，实测可能贵 3–4 倍
        // （英国 openai：virtual51 $0.06，any 实际给了 virtual63 $0.22）。
        // 所以 any 统一改成"自动选该国最便宜的现货运营商"，成本立刻降下来。
        if ("any".equalsIgnoreCase(op)) {
            String cheapest = cheapestOperator(product, country);
            if (cheapest != null) {
                op = cheapest;
            }
        }
        String path = "/user/buy/activation/" + nz(country, "any") + "/" + op + "/" + product;
        JsonNode res = get(path);
        String id = res.path("id").asText(null);
        String phone = res.path("phone").asText(null);
        if (id == null || phone == null) {
            throw new BizException("5sim 拉号失败：" + res.toString());
        }
        BigDecimal cost = BigDecimal.ZERO;
        if (res.has("price") && priceToCny.compareTo(BigDecimal.ZERO) > 0) {
            cost = res.path("price").decimalValue().multiply(priceToCny).setScale(2, java.math.RoundingMode.HALF_UP);
        }
        // 5sim 会返回真实的 expires（ISO 时间），有就用它，没有按 20 分钟兜底
        LocalDateTime expireAt = LocalDateTime.now().plusMinutes(20);
        String exp = res.path("expires").asText(null);
        if (exp != null && !exp.isBlank()) {
            try {
                expireAt = java.time.OffsetDateTime.parse(exp)
                        .atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime();
            } catch (Exception ignored) {
                // 格式变了就回落兜底，不影响拉号
            }
        }
        return new SmsOrder(id, phone, cost, expireAt);
    }

    @Override
    public SmsOrder rent(String product, String country, int days) {
        throw new BizException("5sim 只支持一次性激活，长期租用请用 GOTSMS");
    }

    @Override
    public String pollCode(String providerOrderId) {
        requireKey();
        JsonNode res = get("/user/check/" + providerOrderId);
        JsonNode sms = res.path("sms");
        if (sms.isArray() && !sms.isEmpty()) {
            String code = sms.get(0).path("code").asText("");
            return code.isBlank() ? null : code;
        }
        return null;
    }

    @Override
    public void cancel(String providerOrderId) {
        requireKey();
        try {
            get("/user/cancel/" + providerOrderId);
        } catch (Exception e) {
            // 已经取消过 / 已收码不能退，供应商会返回错误，这里只记日志，不阻断定时任务
            log.warn("5sim 取消订单 {} 失败：{}", providerOrderId, e.getMessage());
        }
    }

    /**
     * 可用国家：走 5sim 的公开价格表 /guest/prices?product=chatgpt，
     * 不需要 key，返回按国家聚合的最低价与可售数量，后台据此给下拉选项。
     */
    @Override
    public List<SmsCountryOffer> catalog(String product) {
        String p = (product == null || product.isBlank()) ? "openai" : product;
        JsonNode root = get("/guest/prices?product=" + p, false);
        JsonNode countries = root.path(p);
        List<SmsCountryOffer> out = new ArrayList<>();
        if (!countries.isObject()) {
            return out;
        }
        countries.fields().forEachRemaining(e -> {
            String country = e.getKey();
            BigDecimal min = null;
            int count = 0;
            var operators = e.getValue().fields();
            while (operators.hasNext()) {
                var op = operators.next().getValue();
                if (op.has("cost")) {
                    BigDecimal c = op.path("cost").decimalValue();
                    if (min == null || c.compareTo(min) < 0) {
                        min = c;
                    }
                }
                count += op.path("count").asInt(0);
            }
            BigDecimal cny = BigDecimal.ZERO;
            if (min != null && priceToCny.compareTo(BigDecimal.ZERO) > 0) {
                cny = min.multiply(priceToCny).setScale(2, java.math.RoundingMode.HALF_UP);
            }
            out.add(new SmsCountryOffer(country, countryName(country),
                    min == null ? BigDecimal.ZERO : min, cny, count));
        });
        // 排序口径：先按「主流可用国家」白名单排（运营选的就是这几个），再按可售量。
        // 纯按可售量排会把埃塞俄比亚顶到第一，运营每次都要往下翻。
        List<String> priority = List.of("usa", "england", "indonesia", "philippines",
                "vietnam", "thailand", "malaysia", "india", "canada", "germany");
        out.sort(Comparator
                .comparingInt((SmsCountryOffer o) -> {
                    int i = priority.indexOf(o.country());
                    return i < 0 ? 1000 : i;
                })
                .thenComparing(Comparator.comparingInt(SmsCountryOffer::count).reversed()));
        return out;
    }

    @Override
    public Map<String, Object> profile() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("provider", provider());
        if (apiKey == null || apiKey.isBlank()) {
            m.put("ready", false);
            m.put("note", "未配置 5sim API Key，先填 app.sms.fivesim.api-key（或环境变量 FIVESIM_KEY）");
            return m;
        }
        try {
            JsonNode me = get("/user/profile", true);
            m.put("ready", true);
            m.put("email", me.path("email").asText(null));
            m.put("balance", me.path("balance").decimalValue());
            m.put("rating", me.path("rating").asInt());
            m.put("frozenBalance", me.path("frozenBalance").decimalValue());
        } catch (Exception e) {
            m.put("ready", false);
            m.put("note", "查询账户失败：" + e.getMessage());
        }
        return m;
    }

    /** 常用国家的中文名，没列到的直接用代码，不影响下单 */
    private String countryName(String code) {
        return switch (code) {
            case "russia" -> "俄罗斯";
            case "indonesia" -> "印尼";
            case "vietnam" -> "越南";
            case "philippines" -> "菲律宾";
            case "usa" -> "美国";
            case "england" -> "英国";
            case "germany" -> "德国";
            case "thailand" -> "泰国";
            case "malaysia" -> "马来西亚";
            case "india" -> "印度";
            case "brazil" -> "巴西";
            case "poland" -> "波兰";
            case "france" -> "法国";
            case "spain" -> "西班牙";
            case "italy" -> "意大利";
            case "netherlands" -> "荷兰";
            case "canada" -> "加拿大";
            case "kyrgyzstan" -> "吉尔吉斯";
            case "kazakhstan" -> "哈萨克";
            case "hongkong" -> "中国香港";
            case "china" -> "中国";
            case "ethiopia" -> "埃塞俄比亚";
            case "mongolia" -> "蒙古";
            case "nepal" -> "尼泊尔";
            case "mozambique" -> "莫桑比克";
            case "luxembourg" -> "卢森堡";
            case "madagascar" -> "马达加斯加";
            case "mauritius" -> "毛里求斯";
            case "montenegro" -> "黑山";
            case "ukraine" -> "乌克兰";
            case "romania" -> "罗马尼亚";
            case "portugal" -> "葡萄牙";
            default -> code;
        };
    }

    /**
     * 选出该国该服务「有货且最便宜」的运营商。
     * 数据来源就是 /guest/prices，不需要额外权限；查不到就返回 null 让 5sim 自己决定。
     */
    private String cheapestOperator(String product, String country) {
        try {
            String p = (product == null || product.isBlank()) ? "openai" : product;
            JsonNode root = get("/guest/prices?product=" + p, false);
            JsonNode ops = root.path(p).path(nz(country, "any"));
            if (!ops.isObject()) {
                return null;
            }
            String best = null;
            BigDecimal bestCost = null;
            var it = ops.fields();
            while (it.hasNext()) {
                var e = it.next();
                JsonNode v = e.getValue();
                int count = v.path("count").asInt(0);
                if (count <= 0 || !v.has("cost")) {
                    continue;
                }
                BigDecimal cost = v.path("cost").decimalValue();
                if (bestCost == null || cost.compareTo(bestCost) < 0) {
                    bestCost = cost;
                    best = e.getKey();
                }
            }
            if (best != null) {
                log.info("5sim {} / {} 自动选最便宜运营商 {}（${}）", country, p, best, bestCost);
            }
            return best;
        } catch (Exception e) {
            log.warn("查询 {} 最优运营商失败，回落 any：{}", country, e.getMessage());
            return null;
        }
    }

    private JsonNode get(String path) {
        return get(path, true);
    }

    private JsonNode get(String path, boolean needAuth) {
        String body;
        try {
            var req = http.get().uri(baseUrl + path);
            if (needAuth) {
                req = req.header("Authorization", "Bearer " + apiKey);
            }
            body = req.retrieve().body(String.class);
        } catch (org.springframework.web.client.RestClientResponseException e) {
            // 5sim 的报错正文才是有效信息（no free phones / balance is low / bad token…），
            // 直接抛 "400 Bad Request" 对运营没意义，必须翻成人话
            throw new BizException(friendly(e.getRawStatusCode(), e.getResponseBodyAsString()));
        } catch (Exception e) {
            throw new BizException("5sim 接口异常：" + e.getMessage());
        }
        try {
            return json.readTree(body == null || body.isBlank() ? "{}" : body);
        } catch (Exception e) {
            throw new BizException("5sim 返回的不是 JSON：" + body);
        }
    }

    /** 把 5sim 的英文错误码翻成后台能直接看懂的话 */
    private String friendly(int status, String body) {
        String b = body == null ? "" : body.toLowerCase();
        if (status == 401 || b.contains("bad token") || b.contains("token is invalid")) {
            return "5sim key 无效或已过期（JWT 有效期一年），去后台重新复制";
        }
        if (b.contains("balance") || b.contains("not enough money") || status == 402) {
            return "5sim 余额不足，先充值再拉号（后台「号码库存」右上角能看到实时余额）";
        }
        if (b.contains("no free phones") || b.contains("no numbers")) {
            return "该国/该服务当前没有可用号码，换国家或错峰再试";
        }
        if (b.contains("no such operator")) {
            return "运营商代码不存在，把 operator 改成 any 或参考国家的表格";
        }
        if (b.contains("no such product")) {
            return "服务代码不存在，核对 5sim 的服务代码（OpenAI 一般是 openai）";
        }
        if (b.contains("order not found")) {
            return "订单不存在，可能已被供应商回收";
        }
        if (status == 429 || b.contains("too many")) {
            return "触发 5sim 限流，等 1–2 分钟再试（别批量狂拉）";
        }
        return "5sim 返回 " + status + "：" + (body == null || body.isBlank() ? "无正文" : body.trim());
    }

    private void requireKey() {
        if (apiKey == null || apiKey.isBlank()) {
            throw new BizException("未配置 5sim API Key（app.sms.fivesim.api-key）");
        }
    }

    private String nz(String v, String def) {
        return v == null || v.isBlank() ? def : v;
    }
}
