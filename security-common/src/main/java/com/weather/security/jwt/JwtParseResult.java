package com.weather.security.jwt;

import java.util.Optional;

/**
 * Kết quả kiểm tra access token: principal khi hợp lệ; expired khi token đúng chữ ký nhưng đã hết hạn; còn lại là token sai
 * (chữ ký, issuer, định dạng, thiếu subject).
 */
public record JwtParseResult(JwtUserPrincipal principal, boolean expired) {

    static JwtParseResult valid(JwtUserPrincipal principal) {
        return new JwtParseResult(principal, false);
    }

    static JwtParseResult ofExpired() {
        return new JwtParseResult(null, true);
    }

    static JwtParseResult invalid() {
        return new JwtParseResult(null, false);
    }

    public Optional<JwtUserPrincipal> asOptional() {
        return Optional.ofNullable(principal);
    }
}
