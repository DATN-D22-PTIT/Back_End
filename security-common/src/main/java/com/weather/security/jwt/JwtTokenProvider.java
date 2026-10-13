package com.weather.security.jwt;

import com.weather.security.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Optional;

/**
 * Sinh và xác thực JWT access token. Dùng chung cho authen-service và các service tài nguyên.
 */
public class JwtTokenProvider {

    public static final String CLAIM_EMAIL = "email";
    public static final String CLAIM_NAME = "name";
    public static final String CLAIM_ROLES = "roles";

    private final JwtProperties properties;
    private final SecretKey key;

    public JwtTokenProvider(JwtProperties properties) {
        if (properties.getSecret() == null || properties.getSecret().getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("jwt.secret must be at least 32 bytes");
        }
        this.properties = properties;
        this.key = Keys.hmacShaKeyFor(properties.getSecret().getBytes(StandardCharsets.UTF_8));
    }

    public String generateAccessToken(String userId, String email, String fullName, Collection<String> roles) {
        Instant now = Instant.now();
        return Jwts.builder()
                .setIssuer(properties.getIssuer())
                .setSubject(userId)
                .claim(CLAIM_EMAIL, email)
                .claim(CLAIM_NAME, fullName)
                .claim(CLAIM_ROLES, List.copyOf(roles))
                .setIssuedAt(Date.from(now))
                .setExpiration(Date.from(now.plusSeconds(properties.getAccessTokenExpiration())))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    /**
     * @return principal nếu token hợp lệ, rỗng nếu token sai chữ ký hoặc hết hạn.
     */
    public Optional<JwtUserPrincipal> parse(String token) {
        return inspect(token).asOptional();
    }

    /**
     * Kiểm tra access token, phân biệt hết hạn (đúng chữ ký, đã quá exp) với token sai (chữ ký, issuer, định dạng, thiếu
     * subject) để trả 403 / 401 khác nhau (xem {@link JwtAuthErrors}).
     */
    public JwtParseResult inspect(String token) {
        try {
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(key)
                    .requireIssuer(properties.getIssuer())
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
            if (claims.getSubject() == null || claims.getSubject().isBlank()) {
                return JwtParseResult.invalid();
            }
            @SuppressWarnings("unchecked")
            List<String> roles = claims.get(CLAIM_ROLES, List.class);
            return JwtParseResult.valid(new JwtUserPrincipal(
                    claims.getSubject(),
                    claims.get(CLAIM_EMAIL, String.class),
                    claims.get(CLAIM_NAME, String.class),
                    roles == null ? List.of() : roles));
        } catch (ExpiredJwtException e) {
            return JwtParseResult.ofExpired();
        } catch (JwtException | IllegalArgumentException e) {
            return JwtParseResult.invalid();
        }
    }

    public long getAccessTokenExpiration() {
        return properties.getAccessTokenExpiration();
    }

    public long getRefreshTokenExpiration() {
        return properties.getRefreshTokenExpiration();
    }
}
