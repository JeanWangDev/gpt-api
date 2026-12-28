package com.aipassly.proxy;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * AI 账号代理运营后台 - 启动类
 * <p>
 * 关闭 Spring Security 的默认内存用户（本项目登录全部走自研 JWT 过滤器），
 * 否则每次启动都会打印一条用不上的 "Using generated security password"。
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableScheduling
public class ProxyApplication {
    public static void main(String[] args) {
        SpringApplication.run(ProxyApplication.class, args);
    }
}
