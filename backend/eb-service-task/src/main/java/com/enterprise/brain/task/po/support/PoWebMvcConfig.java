package com.enterprise.brain.task.po.support;

import jakarta.annotation.Resource;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * PO 模块拦截器注册。
 * <p>PoContextInterceptor 把 Skill 包的 X-Trace-Id / X-Tenant-Id / Authorization
 * 等 HTTP Headers 塞进 ThreadLocal，供 Controller / ControllerAdvice 统一取用。</p>
 */
@Configuration
public class PoWebMvcConfig implements WebMvcConfigurer {

    @Resource
    private PoContextInterceptor poContextInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(poContextInterceptor)
                .addPathPatterns(
                        "/api/v1/po/**",
                        "/api/v1/requisitions",
                        "/api/v1/batches/**",
                        "/api/v1/trace",
                        "/api/v1/push/**",
                        "/api/v1/health");
    }
}
