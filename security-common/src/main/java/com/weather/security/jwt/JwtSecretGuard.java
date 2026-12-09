package com.weather.security.jwt;

import java.nio.charset.StandardCharsets;

/**
 * Chặn khởi động khi khóa ký JWT không an toàn: thiếu, ngắn hơn 32 byte, hoặc vẫn là khóa mặc định ghi trong yml (khóa này
 * công khai trên GitHub, ai cũng tự ký được token). Khóa mặc định chỉ được dùng khi bật rõ {@code jwt.allow-default-secret}
 * (biến môi trường {@code JWT_ALLOW_DEFAULT_SECRET=true}, chỉ cho máy dev / test).
 */
public final class JwtSecretGuard {

    /** Khóa mặc định trong application.yml của các service (giá trị dự phòng của ${JWT_SECRET:...}). */
    public static final String DEFAULT_DEV_SECRET = "WEATHER_FORECAST_SECRET_KEY_CHANGE_ME_2026_AT_LEAST_32_BYTES";

    private JwtSecretGuard() {
    }

    /** Ném IllegalStateException nếu khóa không dùng được; trả lại khóa nếu hợp lệ. */
    public static String requireSafe(String secret, boolean allowDefaultSecret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("jwt.secret must be at least 32 bytes");
        }
        if (DEFAULT_DEV_SECRET.equals(secret) && !allowDefaultSecret) {
            throw new IllegalStateException("jwt.secret is the public default key: set JWT_SECRET (random, >= 32 bytes), "
                    + "or JWT_ALLOW_DEFAULT_SECRET=true on a development machine only");
        }
        return secret;
    }
}
