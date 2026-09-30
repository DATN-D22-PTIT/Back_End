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
 * cho Photon / Nominatim.
 */
@Configuration
public class ResilienceConfig {

    public static final String PHOTON = "photon";
    public static final String NOMINATIM = "nominatim";

    @Bean
    public RateLimiter photonRateLimiter(AppProperties props) {
        return rateLimiter(PHOTON, props.getGeo().getPhoton());
    }

    @Bean
    public RateLimiter nominatimRateLimiter(AppProperties props) {
        return rateLimiter(NOMINATIM, props.getGeo().getNominatim());
    }

    @Bean
    public CircuitBreaker photonCircuitBreaker() {
        return circuitBreaker(PHOTON);
    }

    @Bean
    public CircuitBreaker nominatimCircuitBreaker() {
        return circuitBreaker(NOMINATIM);
    }

    private static RateLimiter rateLimiter(String name, AppProperties.Upstream upstream) {
        return RateLimiter.of(name, RateLimiterConfig.custom()
                .limitForPeriod(Math.max(1, upstream.getRequestsPerSecond()))
                .limitRefreshPeriod(Duration.ofSeconds(1))
                .timeoutDuration(upstream.getMaxWait() == null ? Duration.ZERO : upstream.getMaxWait())
                .build());
    }

    private static CircuitBreaker circuitBreaker(String name) {
        return CircuitBreaker.of(name, CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .slowCallDurationThreshold(Duration.ofSeconds(4))
                .slowCallRateThreshold(80)
                .waitDurationInOpenState(Duration.ofSeconds(60))
                .permittedNumberOfCallsInHalfOpenState(2)
                .build());
    }
}
