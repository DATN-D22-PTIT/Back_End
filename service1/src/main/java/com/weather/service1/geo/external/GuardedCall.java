package com.weather.service1.geo.external;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.ratelimiter.RateLimiter;
import lombok.extern.slf4j.Slf4j;

import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Gọi nguồn ngoài qua CircuitBreaker + RateLimiter (chờ lượt theo timeoutDuration của limiter). Hết lượt / mạch mở / lỗi -> Optional.empty(),
 * phía gọi tự lui về kết quả nội bộ.
 */
@Slf4j
final class GuardedCall {

    private GuardedCall() {
    }

    static <T> Optional<T> run(String name, CircuitBreaker breaker, RateLimiter limiter, Supplier<T> call) {
        if (!breaker.tryAcquirePermission()) {
            log.debug("{}: circuit breaker đang mở, bỏ qua", name);
            return Optional.empty();
        }
        if (!limiter.acquirePermission()) {
            breaker.releasePermission();
            log.debug("{}: hết lượt rate limit, bỏ qua", name);
            return Optional.empty();
        }
        long start = System.nanoTime();
        try {
            T result = call.get();
            breaker.onSuccess(System.nanoTime() - start, TimeUnit.NANOSECONDS);
            return Optional.ofNullable(result);
        } catch (RuntimeException e) {
            breaker.onError(System.nanoTime() - start, TimeUnit.NANOSECONDS, e);
            log.warn("{} lỗi: {}", name, e.toString());
            return Optional.empty();
        }
    }
}
