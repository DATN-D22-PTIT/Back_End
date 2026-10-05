package com.weather.service2.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.commons.dto.ApiResponse;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.ApiPaths;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Giới hạn số request của endpoint public theo IP (đặc biệt search / resolve / dự báo), tránh lạm dụng nguồn ngoài.
 * Chỉ áp dụng cho /api/v1/locations/** (trừ /current, /recent yêu cầu đăng nhập) và /api/v1/forecast/**.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
@RequiredArgsConstructor
public class RateLimitFilter extends OncePerRequestFilter {

    private static final String CODE = "error.tooManyRequests";

    private final AppProperties props;
    private final RequestMessages messages;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, RateLimiter> limiters = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        AppProperties.RateLimit cfg = props.getSecurity().getRateLimit();
        if (!cfg.isEnabled() || !isLimited(request.getRequestURI())) {
            chain.doFilter(request, response);
            return;
        }
        RateLimiter limiter = limiters.computeIfAbsent(clientIp(request), this::newLimiter);
        if (!limiter.acquirePermission()) {
            response.setStatus(429);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            objectMapper.writeValue(response.getOutputStream(),
                    ApiResponse.error(CODE, messages.get(request, CODE)));
            return;
        }
        chain.doFilter(request, response);
    }

    private RateLimiter newLimiter(String ip) {
        AppProperties.RateLimit cfg = props.getSecurity().getRateLimit();
        return RateLimiter.of(ip, RateLimiterConfig.custom()
                .limitForPeriod(Math.max(1, cfg.getRequestsPerSecond()))
                .limitRefreshPeriod(Duration.ofSeconds(1))
                .timeoutDuration(Duration.ZERO)
                .build());
    }

    private static boolean isLimited(String path) {
        if (path.startsWith(ApiPaths.LOCATIONS + "/current") || path.startsWith(ApiPaths.LOCATIONS + "/recent")) {
            return false;
        }
        return path.startsWith(ApiPaths.LOCATIONS) || path.startsWith(ApiPaths.FORECAST);
    }

    /** IP client, ưu tiên X-Forwarded-For (gateway/proxy) rồi remoteAddr. */
    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma > 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        return request.getRemoteAddr();
    }
}
