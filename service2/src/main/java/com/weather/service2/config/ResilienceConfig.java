package com.weather.service2.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Rate limiter + circuit breaker cho Open-Meteo (nguồn dự báo / quan trắc). Ngưỡng từ app.forecast.*.
 */
@Configuration
public class ResilienceConfig {

    public static final String OPEN_METEO = "open-meteo";

    @Bean
    public RateLimiter openMeteoRateLimiter(AppProperties props) {
        AppProperties.Forecast f = props.getForecast();
        return RateLimiter.of(OPEN_METEO, RateLimiterConfig.custom()
                .limitForPeriod(Math.max(1, f.getRequestsPerSecond()))
                .limitRefreshPeriod(Duration.ofSeconds(1))
                .timeoutDuration(Duration.ZERO)
                .build());
    }

    @Bean
    public CircuitBreaker openMeteoCircuitBreaker(AppProperties props) {
        AppProperties.CircuitBreakerProps cb = props.getForecast().getCircuitBreaker();
        return CircuitBreaker.of(OPEN_METEO, CircuitBreakerConfig.custom()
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
