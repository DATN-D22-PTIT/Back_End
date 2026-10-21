package com.weather.service2.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.commons.dto.ApiResponse;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.ApiPaths;
import com.weather.service2.util.ClientIpUtils;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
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
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Giới hạn số request của endpoint public theo IP (đặc biệt search / resolve / dự báo), tránh lạm dụng nguồn ngoài.
 * Chỉ áp dụng cho /api/v1/locations/** (trừ /current, /recent yêu cầu đăng nhập) và /api/v1/forecast/**.
 * <p>
 * IP client: util/ClientIpUtils (X-Forwarded-For chỉ được tin khi kết nối đến từ app.security.rate-limit.trusted-proxies).
 * Bộ đếm theo IP nằm trong một bảng LRU có giới hạn (max-clients) và bỏ IP rảnh quá client-idle-ttl, nên bộ nhớ không
 * phình theo số IP từng gặp. Bỏ một IP rảnh không đổi kết quả vì hạn mức của nó đã làm mới (chu kỳ 1 giây).
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
@RequiredArgsConstructor
public class RateLimitFilter extends OncePerRequestFilter {

    private static final String CODE = "error.tooManyRequests";

    private final AppProperties props;
    private final RequestMessages messages;
    private final ObjectMapper objectMapper;
    /** IP -> bộ đếm, thứ tự truy cập (đầu = lâu không truy cập nhất); chỉ dùng khi giữ khóa của chính map. */
    private final LinkedHashMap<String, ClientLimiter> limiters = new LinkedHashMap<>(256, 0.75f, true);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        AppProperties.RateLimit cfg = props.getSecurity().getRateLimit();
        if (!cfg.isEnabled() || !isLimited(request.getRequestURI())) {
            chain.doFilter(request, response);
            return;
        }
        String ip = ClientIpUtils.clientIp(request.getRemoteAddr(), request.getHeader(ClientIpUtils.X_FORWARDED_FOR),
                cfg.getTrustedProxies());
        if (!limiterFor(ip, System.currentTimeMillis()).acquirePermission()) {
            response.setStatus(429);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            objectMapper.writeValue(response.getOutputStream(),
                    ApiResponse.error(CODE, messages.get(request, CODE)));
            return;
        }
        chain.doFilter(request, response);
    }

    /** Bộ đếm của IP (tạo nếu chưa có); dọn IP rảnh và giữ số IP ≤ max-clients. */
    RateLimiter limiterFor(String ip, long nowMillis) {
        AppProperties.RateLimit cfg = props.getSecurity().getRateLimit();
        long idleMillis = cfg.getClientIdleTtl() == null ? 0 : Math.max(1_000L, cfg.getClientIdleTtl().toMillis());
        int maxClients = Math.max(1, cfg.getMaxClients());
        synchronized (limiters) {
            if (idleMillis > 0) {
                evictIdle(nowMillis - idleMillis);
            }
            ClientLimiter client = limiters.get(ip);
            if (client == null) {
                client = new ClientLimiter(newLimiter(ip, cfg));
                limiters.put(ip, client);
                Iterator<Map.Entry<String, ClientLimiter>> it = limiters.entrySet().iterator();
                while (limiters.size() > maxClients && it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
            client.lastAccessMillis = nowMillis;
            return client.limiter;
        }
    }

    /** Số IP đang theo dõi (kiểm thử). */
    int trackedClients() {
        synchronized (limiters) {
            return limiters.size();
        }
    }

    /** Bỏ các IP truy cập lần cuối trước {@code cutoffMillis}; map theo thứ tự truy cập nên chỉ cần duyệt từ đầu. */
    private void evictIdle(long cutoffMillis) {
        Iterator<ClientLimiter> it = limiters.values().iterator();
        while (it.hasNext()) {
            if (it.next().lastAccessMillis >= cutoffMillis) {
                return;
            }
            it.remove();
        }
    }

    private static RateLimiter newLimiter(String ip, AppProperties.RateLimit cfg) {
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

    /** Bộ đếm của một IP và thời điểm truy cập gần nhất. */
    private static final class ClientLimiter {
        private final RateLimiter limiter;
        private long lastAccessMillis;

        private ClientLimiter(RateLimiter limiter) {
            this.limiter = limiter;
        }
    }
}
