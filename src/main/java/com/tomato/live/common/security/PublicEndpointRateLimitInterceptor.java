package com.tomato.live.common.security;

import com.tomato.live.common.api.ApiErrorWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;

public class PublicEndpointRateLimitInterceptor implements HandlerInterceptor {

    private final RedisTemplate<String, String> redisTemplate;
    private final ApiErrorWriter errorWriter;
    private final Duration window;
    private final int requestLimit;
    private final Map<String, Integer> limits = Map.of(
            "/api/v1/auth/login", 20,
            "/api/v1/auth/register", 10,
            "/api/payments/webhook", 120,
            "/api/eval/actors", 5);

    public PublicEndpointRateLimitInterceptor(RedisTemplate<String, String> redisTemplate,
                                              ApiErrorWriter errorWriter,
                                              Duration window,
                                              int requestLimit) {
        if (window == null || window.isZero() || window.isNegative() || requestLimit < 1) {
            throw new IllegalArgumentException("Rate-limit window and request limit must be positive");
        }
        this.redisTemplate = redisTemplate;
        this.errorWriter = errorWriter;
        this.window = window;
        this.requestLimit = requestLimit;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        Integer endpointLimit = limits.get(request.getRequestURI());
        if (endpointLimit == null || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String remoteAddress = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
        String key = "tomato:rate-limit:" + digest(remoteAddress) + ":" + endpointLimitKey(request.getRequestURI());
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redisTemplate.expire(key, window);
            }
            int effectiveLimit = Math.min(endpointLimit, requestLimit);
            if (count == null || count > effectiveLimit) {
                response.setHeader("Retry-After", Long.toString(Math.max(1, window.toSeconds())));
                errorWriter.write(request, response, HttpStatus.TOO_MANY_REQUESTS.value(),
                        "Too Many Requests", "Request rate limit exceeded");
                return false;
            }
            return true;
        } catch (DataAccessException exception) {
            errorWriter.write(request, response, HttpStatus.SERVICE_UNAVAILABLE.value(),
                    "Service Unavailable", "Rate-limit service is unavailable");
            return false;
        }
    }

    private String endpointLimitKey(String path) {
        return path.replace('/', ':');
    }

    private String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
