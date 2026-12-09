package com.weather.security.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "jwt")
public class JwtProperties {

    /** Khóa ký HMAC-SHA256, tối thiểu 32 byte (256 bit). */
    private String secret;

    /**
     * Cho phép dùng khóa mặc định công khai trong yml ({@link com.weather.security.jwt.JwtSecretGuard}). Chỉ bật trên máy dev /
     * test (JWT_ALLOW_DEFAULT_SECRET=true); production phải đặt JWT_SECRET.
     */
    private boolean allowDefaultSecret = false;

    /** Thời gian sống của access token (giây). */
    private long accessTokenExpiration = 900;

    /** Thời gian sống của refresh token (giây). */
    private long refreshTokenExpiration = 604800;

    private String issuer = "weather-forecast-authen";
}
