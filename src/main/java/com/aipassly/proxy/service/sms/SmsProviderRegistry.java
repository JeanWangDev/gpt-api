package com.aipassly.proxy.service.sms;

import com.aipassly.proxy.common.BizException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 供应商注册表：业务层只说"用 FIVESIM"或"用默认供应商"，具体实现从这里取。
 * 新接一家只要写一个 SmsProviderAdapter 实现并注入即可。
 */
@Component
public class SmsProviderRegistry {

    private final Map<String, SmsProviderAdapter> adapters;

    public SmsProviderRegistry(List<SmsProviderAdapter> list) {
        this.adapters = list.stream().collect(Collectors.toMap(SmsProviderAdapter::provider, Function.identity()));
    }

    public SmsProviderAdapter get(String provider) {
        SmsProviderAdapter a = adapters.get(provider == null ? "" : provider.toUpperCase());
        if (a == null) {
            throw new BizException("不支持的号码供应商：" + provider + "，已支持 " + adapters.keySet());
        }
        return a;
    }

    public boolean supports(String provider) {
        return adapters.containsKey(provider == null ? "" : provider.toUpperCase());
    }

    public List<String> providers() {
        return adapters.keySet().stream().sorted().toList();
    }
}
