package com.weather.service1.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Rate limiter (chờ tối đa app.geo.*.max-wait, hết lượt thì bỏ qua nguồn ngoài, chỉ trả kết quả nội bộ) và circuit breaker
 * cho Photon / Nominatim. Ngưỡng lấy từ app.geo.rate-limit-refresh-period và app.geo.circuit-breaker.*.
 */
@Configuration
public class ResilienceConfig {

    public static final String PHOTON = "photon";
    public static final String NOMINATIM = "nominatim";

    @Bean
    public RateLimiter photonRateLimiter(AppProperties props) {
        return rateLimiter(PHOTON, props.getGeo().getPhoton(), props.getGeo().getRateLimitRefreshPeriod());
    }

    @Bean
    public RateLimiter nominatimRateLimiter(AppProperties props) {
        return rateLimiter(NOMINATIM, props.getGeo().getNominatim(), props.getGeo().getRateLimitRefreshPeriod());
    }

    @Bean
    public CircuitBreaker photonCircuitBreaker(AppProperties props) {
        return circuitBreaker(PHOTON, props.getGeo().getCircuitBreaker());
    }

    @Bean
    public CircuitBreaker nominatimCircuitBreaker(AppProperties props) {
        return circuitBreaker(NOMINATIM, props.getGeo().getCircuitBreaker());
    }

    private static RateLimiter rateLimiter(String name, AppProperties.Upstream upstream, Duration refreshPeriod) {
        return RateLimiter.of(name, RateLimiterConfig.custom()
                .limitForPeriod(Math.max(1, upstream.getRequestsPerSecond()))
                .limitRefreshPeriod(refreshPeriod)
                .timeoutDuration(upstream.getMaxWait() == null ? Duration.ZERO : upstream.getMaxWait())
                .build());
    }

    private static CircuitBreaker circuitBreaker(String name, AppProperties.CircuitBreakerProps cb) {
        return CircuitBreaker.of(name, CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(cb.getSlidingWindowSize())
                .minimumNumberOfCalls(cb.getMinimumNumberOfCalls())
                .failureRateThreshold(cb.getFailureRateThreshold())
                .slowCallDurationThreshold(cb.getSlowCallDurationThreshold())
                .slowCallRateThreshold(cb.getSlowCallRateThreshold())
                .waitDurationInOpenState(cb.getWaitDurationInOpenState())
                .permittedNumberOfCallsInHalfOpenState(cb.getPermittedNumberOfCallsInHalfOpenState())
                .build());
    }
}
