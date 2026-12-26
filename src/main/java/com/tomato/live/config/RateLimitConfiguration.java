package com.tomato.live.config;

import com.tomato.live.common.api.ApiErrorWriter;
import com.tomato.live.common.security.PublicEndpointRateLimitInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Duration;

@Configuration
@ConditionalOnProperty(prefix = "app.security.rate-limit", name = "enabled", havingValue = "true")
public class RateLimitConfiguration implements WebMvcConfigurer {

    private final PublicEndpointRateLimitInterceptor interceptor;

    public RateLimitConfiguration(RedisTemplate<String, String> redisTemplate,
                                  ApiErrorWriter errorWriter,
                                  @Value("${app.security.rate-limit.window:PT1M}") Duration window,
                                  @Value("${app.security.rate-limit.public-request-limit:60}") int requestLimit) {
        this.interceptor = new PublicEndpointRateLimitInterceptor(redisTemplate, errorWriter, window, requestLimit);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor);
    }
}