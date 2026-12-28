package com.aipassly.proxy.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/**
 * 代充授权（ChatGPT accessToken）有效性校验。
 *
 * 客户从 chatgpt.com/api/auth/session 复制来的那段内容里带 accessToken，
 * 这串东西会过期、也会被客户「登出所有设备」作废。不校验直接拿去上游充值，
 * 出现的就是「充到一半 401」「上游退单」这类返工。
 *
 * 分两层：
 * 1）本地解析（零网络）：结构、exp 是否过期、账号邮箱、当前档位；
 * 2）联网探测（可关）：拿 token 请求 chatgpt.com/backend-api/me，
 *    200 = 有效，401/403 = 失效，网络不通 = 未验证（不拦单，后台标黄）。
 *
 * 服务器在国内时 chatgpt.com 直连不通，可在 app.cgpt.verify.proxy 配 http 代理；
 * 部署到海外机器后直连即可，不用配。
 */
@Slf4j
@Component
public class ChatGptSessionVerifier {

    /** VALID 有效 / EXPIRED 已过期 / INVALID 无效 / UNVERIFIED 未能联网校验 */
    public record Result(String status, String email, String planType, Long exp, String note) {
        public boolean usable() {
            return "VALID".equals(status) || "UNVERIFIED".equals(status);
        }
    }

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http;
    private final boolean remoteEnabled;
    private final int timeoutMs;
    /** 严格模式：连不上 OpenAI 时也不接受（默认宽松，标记未校验但放行） */
    private final boolean strict;

    public ChatGptSessionVerifier(
            @Value("${app.cgpt.verify.remote:true}") boolean remoteEnabled,
            @Value("${app.cgpt.verify.proxy:}") String proxy,
            @Value("${app.cgpt.verify.timeout-ms:6000}") int timeoutMs,
            @Value("${app.cgpt.verify.strict:false}") boolean strict
    ) {
        this.remoteEnabled = remoteEnabled;
        this.timeoutMs = timeoutMs;
        this.strict = strict;
        HttpClient.Builder b = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeoutMs))
                .followRedirects(HttpClient.Redirect.NORMAL);
        if (proxy != null && !proxy.isBlank()) {
            try {
                URI u = URI.create(proxy.trim());
                b.proxy(ProxySelector.of(new InetSocketAddress(u.getHost(), u.getPort())));
                log.info("ChatGPT 授权校验走代理：{}", proxy);
            } catch (Exception e) {
                log.warn("代理地址配错了，忽略：{}", proxy);
            }
        }
        this.http = b.build();
    }

    /** 这单能不能往下走：VALID 一定行；UNVERIFIED 看是否开了严格模式 */
    public boolean acceptable(Result r) {
        if (r == null) {
            return false;
        }
        return "VALID".equals(r.status()) || (r.usable() && !strict);
    }

    public Result verify(String rawToken) {
        Result local = parse(rawToken);
        if (!local.usable()) {
            return local;
        }
        if (!remoteEnabled) {
            return new Result("UNVERIFIED", local.email(), local.planType(), local.exp(), "未开启联网校验");
        }
        String token = rawToken.trim();
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://chatgpt.com/backend-api/me"))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/json")
                    .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/131.0 Safari/537.36")
                    .GET()
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            int code = res.statusCode();
            if (code == 200) {
                String email = local.email();
                try {
                    JsonNode n = json.readTree(res.body());
                    if (n.path("email").isTextual() && !n.path("email").asText().isBlank()) {
                        email = n.path("email").asText();
                    }
                } catch (Exception ignored) {
                }
                return new Result("VALID", email, local.planType(), local.exp(), "OpenAI 已确认该授权有效");
            }
            if (code == 401 || code == 403) {
                return new Result("INVALID", local.email(), local.planType(), local.exp(),
                        "OpenAI 拒绝了这个授权（已失效或被登出），请客户重新拿一次");
            }
            return new Result("UNVERIFIED", local.email(), local.planType(), local.exp(),
                    "探测返回 HTTP " + code + "，状态未知");
        } catch (Exception e) {
            return new Result("UNVERIFIED", local.email(), local.planType(), local.exp(),
                    "服务器连不上 chatgpt.com（" + e.getClass().getSimpleName() + "），未联网校验");
        }
    }

    /** 只做本地解析：不算网络 */
    public Result parse(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return new Result("INVALID", null, null, null, "没有拿到授权内容");
        }
        String token = rawToken.trim();
        if (token.startsWith("eyJ") && token.split("\\.").length >= 2) {
            return parseJwt(token);
        }
        // 客户可能把整段 session JSON 贴进来
        try {
            JsonNode n = json.readTree(token);
            String inner = n.path("accessToken").asText(null);
            if (inner == null) {
                inner = n.path("access_token").asText(null);
            }
            if (inner == null || inner.isBlank()) {
                return new Result("INVALID", null, null, null, "这段内容里没有 accessToken，让客户整段复制 chatgpt.com/api/auth/session 的内容");
            }
            String email = n.path("user").path("email").asText(null);
            Result r = parseJwt(inner);
            return new Result(r.status(), email != null && !email.isBlank() ? email : r.email(),
                    r.planType(), r.exp(), r.note());
        } catch (Exception e) {
            return new Result("INVALID", null, null, null, "认不出这段内容，要是 accessToken 原文或整段 session JSON");
        }
    }

    private Result parseJwt(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length < 2) {
                return new Result("INVALID", null, null, null, "不是有效的 accessToken");
            }
            String payload = new String(Base64.getUrlDecoder().decode(pad(parts[1])), StandardCharsets.UTF_8);
            JsonNode n = json.readTree(payload);

            String email = n.path("email").asText(null);
            if (email == null || email.isBlank()) {
                // ChatGPT token 把邮箱放在 https://api.openai.com/profile 里
                email = n.path("https://api.openai.com/profile").path("email").asText(null);
            }
            String plan = n.path("https://api.openai.com/auth").path("chatgpt_plan_type").asText(null);
            Long exp = n.path("exp").isNumber() ? n.path("exp").asLong() : null;

            if (exp != null && Instant.now().getEpochSecond() > exp) {
                return new Result("EXPIRED", email, plan, exp, "授权已过期（token exp 已过），让客户重拿");
            }
            return new Result("VALID", email, plan, exp, "本地校验通过");
        } catch (Exception e) {
            return new Result("INVALID", null, null, null, "accessToken 解析失败，可能复制不完整");
        }
    }

    private String pad(String s) {
        int m = s.length() % 4;
        return m == 0 ? s : s + "=".repeat(4 - m);
    }
}
