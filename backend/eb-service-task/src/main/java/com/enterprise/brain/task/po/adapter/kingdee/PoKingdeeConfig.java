package com.enterprise.brain.task.po.adapter.kingdee;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

/**
 * 采购下单金蝶 adapter 自动配置。
 * <p>{@code po.kingdee.enabled=true} 时才装配；false 时整个 adapter 包的 Bean 都不会注册，
 * 现有 KingdeeService 完全不受影响。</p>
 */
@Slf4j
@Configuration
public class PoKingdeeConfig {

    /** 采购下单 adapter 专用 RestTemplate —— 用 PoKingdeeProperties 的超时配置，跟现有 KingdeeService 互不干扰 */
    @Bean("poKingdeeRestTemplate")
    @ConditionalOnProperty(name = "po.kingdee.enabled", havingValue = "true")
    public RestTemplate poKingdeeRestTemplate(PoKingdeeProperties props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.getConnectTimeoutMs());
        // 读写操作用同一个 RestTemplate，读超时作为默认值；写超时在 BillClient.call() 里显式处理（超时抛 Timeout(write=true)）
        factory.setReadTimeout(props.getReadTimeoutMs());
        RestTemplate rt = new RestTemplate(factory);
        log.info("[PO-Kingdee] RestTemplate 初始化完成, connectTimeout={}ms, readTimeout={}ms",
                props.getConnectTimeoutMs(), props.getReadTimeoutMs());
        return rt;
    }

    /** 多 Pod 部署时可选的 RedisTemplate —— useRedisCache=true 且 Spring 容器有 RedisConnectionFactory 时才创建 */
    @Bean("poKingdeeSessionRedisTemplate")
    @ConditionalOnProperty(name = {"po.kingdee.enabled", "po.kingdee.use-redis-cache"},
                           havingValue = "true")
    public RedisTemplate<String, SessionState> poKingdeeSessionRedisTemplate(
            @Nullable RedisConnectionFactory connectionFactory, ObjectMapper objectMapper) {
        RedisTemplate<String, SessionState> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);
        StringRedisSerializer keySer = new StringRedisSerializer();
        GenericJackson2JsonRedisSerializer valueSer = new GenericJackson2JsonRedisSerializer(objectMapper);
        template.setKeySerializer(keySer);
        template.setHashKeySerializer(keySer);
        template.setValueSerializer(valueSer);
        template.setHashValueSerializer(valueSer);
        template.afterPropertiesSet();
        log.info("[PO-Kingdee] RedisTemplate(String→SessionState) 初始化完成");
        return template;
    }
}
