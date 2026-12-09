package com.weather.gateway.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import com.weather.gateway.component.GatewayMessages;
import com.weather.gateway.config.GatewayI18nConfig;
import com.weather.gateway.config.GatewayI18nProperties;
import com.weather.gateway.config.GatewaySecurityProperties;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtAuthGlobalFilterTest {

    private static final String SECRET = "TEST_SECRET_KEY_FOR_GATEWAY_FILTER_AT_LEAST_32_BYTES_LONG";
    private static final String ISSUER = "weather-forecast-authen";

    private final JwtAuthGlobalFilter filter = new JwtAuthGlobalFilter(
            new GatewaySecurityProperties(List.of("/api/v1/auth/**", "/api/v1/map/**", "/api/v1/geo/**"), List.of("/api/v1/auth/**")),
            SECRET, false, ISSUER,
            new GatewayMessages(GatewayI18nConfig.createMessageSource(),
                    new GatewayI18nProperties("vi", List.of("vi", "en"))));

    @Test
    void defaultPublicSecretIsRejectedUnlessAllowed() {
        GatewayMessages messages = new GatewayMessages(GatewayI18nConfig.createMessageSource(),
                new GatewayI18nProperties("vi", List.of("vi", "en")));
        GatewaySecurityProperties security = new GatewaySecurityProperties(List.of(), List.of());
        assertThatThrownBy(() -> new JwtAuthGlobalFilter(security, JwtAuthGlobalFilter.DEFAULT_DEV_SECRET, false, ISSUER,
                messages)).isInstanceOf(IllegalStateException.class);
        assertThat(new JwtAuthGlobalFilter(security, JwtAuthGlobalFilter.DEFAULT_DEV_SECRET, true, ISSUER, messages))
                .isNotNull();
    }

    @Test
    void publicPathWithValidTokenForwardsIdentity() {
        Result r = run(MockServerHttpRequest.post("/api/v1/geo/my-location")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(SECRET, ISSUER, 60_000)));
        assertThat(r.forwarded).isNotNull();
        assertThat(r.forwarded.getHeaders().getFirst("X-User-Id")).isEqualTo("user-123");
        assertThat(r.forwarded.getHeaders().getFirst("X-User-Email")).isEqualTo("a@b.vn");
        assertThat(r.forwarded.getHeaders().getFirst("X-User-Roles")).isEqualTo("USER,ADMIN");
    }

    @Test
    void publicPathWithInvalidTokenIsAnonymous() {
        for (String token : List.of("Bearer abc.def.ghi",
                "Bearer " + token("OTHER_SECRET_KEY_FOR_GATEWAY_FILTER_AT_LEAST_32_BYTES", ISSUER, 60_000),
                "Bearer " + token("OTHER_SECRET_KEY_FOR_GATEWAY_FILTER_AT_LEAST_32_BYTES", ISSUER, -60_000),
                "Bearer " + token(SECRET, "other-issuer", 60_000))) {
            Result r = run(MockServerHttpRequest.get("/api/v1/map/config").header(HttpHeaders.AUTHORIZATION, token));
            assertThat(r.status).isNull();
            assertThat(r.forwarded).isNotNull();
            assertThat(r.forwarded.getHeaders().containsKey("X-User-Id")).isFalse();
        }
    }

    @Test
    void expiredTokenIsForbiddenExceptSelfAuthenticatedPaths() {
        String expired = "Bearer " + token(SECRET, ISSUER, -60_000);
        // Public và bắt buộc đăng nhập: token hết hạn -> 403 gateway.token.expired, không chuyển tiếp.
        for (String path : List.of("/api/v1/map/config", "/api/v1/service2/data")) {
            MockServerWebExchange ex = exchange(MockServerHttpRequest.get(path).header(HttpHeaders.AUTHORIZATION, expired));
            assertThat(ex.getResponse().getStatusCode().value()).isEqualTo(HttpStatus.FORBIDDEN.value());
            assertThat(body(ex)).contains("\"code\":\"gateway.token.expired\"").contains("hết hạn");
        }
        // authen-service tự kiểm tra token: gateway cho qua như khách (đăng nhập lại khi còn giữ token cũ).
        Result auth = run(MockServerHttpRequest.post("/api/v1/auth/login").header(HttpHeaders.AUTHORIZATION, expired));
        assertThat(auth.status).isNull();
        assertThat(auth.forwarded.getHeaders().containsKey("X-User-Id")).isFalse();
    }

    @Test
    void publicPathStripsSpoofedHeaders() {
        Result r = run(MockServerHttpRequest.get("/api/v1/geo/reverse")
                .header("X-User-Id", "hacker").header("X-User-Roles", "ADMIN").header("X-User-Email", "x@y.z"));
        assertThat(r.forwarded).isNotNull();
        assertThat(r.forwarded.getHeaders().containsKey("X-User-Id")).isFalse();
        assertThat(r.forwarded.getHeaders().containsKey("X-User-Roles")).isFalse();
        assertThat(r.forwarded.getHeaders().containsKey("X-User-Email")).isFalse();
    }

    @Test
    void publicPathValidTokenOverridesSpoofedHeader() {
        Result r = run(MockServerHttpRequest.get("/api/v1/geo/reverse").header("X-User-Id", "hacker")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(SECRET, ISSUER, 60_000)));
        assertThat(r.forwarded.getHeaders().get("X-User-Id")).containsExactly("user-123");
    }

    @Test
    void protectedPathStillRequiresToken() {
        Result missing = run(MockServerHttpRequest.get("/api/v1/service2/data"));
        assertThat(missing.status).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(missing.forwarded).isNull();

        Result invalid = run(MockServerHttpRequest.get("/api/v1/service2/data").header(HttpHeaders.AUTHORIZATION, "Bearer xyz"));
        assertThat(invalid.status).isEqualTo(HttpStatus.UNAUTHORIZED);

        Result wrongKey = run(MockServerHttpRequest.get("/api/v1/service2/data").header(HttpHeaders.AUTHORIZATION,
                "Bearer " + token("OTHER_SECRET_KEY_FOR_GATEWAY_FILTER_AT_LEAST_32_BYTES", ISSUER, 60_000)));
        assertThat(wrongKey.status).isEqualTo(HttpStatus.UNAUTHORIZED);

        Result expired = run(MockServerHttpRequest.get("/api/v1/service2/data")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(SECRET, ISSUER, -60_000)));
        assertThat(expired.status).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(expired.forwarded).isNull();

        Result ok = run(MockServerHttpRequest.get("/api/v1/service2/data").header("X-User-Id", "hacker")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(SECRET, ISSUER, 60_000)));
        assertThat(ok.status).isNull();
        assertThat(ok.forwarded.getHeaders().get("X-User-Id")).containsExactly("user-123");
    }

    @Test
    void unauthorizedBodyIsLocalizedByAcceptLanguage() {
        MockServerWebExchange vi = exchange(MockServerHttpRequest.get("/api/v1/service2/data"));
        assertThat(body(vi)).contains("\"code\":\"gateway.token.missing\"").contains("Thiếu access token");

        MockServerWebExchange en = exchange(MockServerHttpRequest.get("/api/v1/service2/data")
                .header(HttpHeaders.ACCEPT_LANGUAGE, "en-US,en;q=0.9")
                .header(HttpHeaders.AUTHORIZATION, "Bearer xyz"));
        assertThat(body(en)).contains("\"code\":\"gateway.token.invalid\"")
                .contains("Access token is invalid");
        MockServerWebExchange expiredEn = exchange(MockServerHttpRequest.get("/api/v1/service2/data")
                .header(HttpHeaders.ACCEPT_LANGUAGE, "en")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(SECRET, ISSUER, -60_000)));
        assertThat(body(expiredEn)).contains("\"code\":\"gateway.token.expired\"").contains("Your session has expired");

        // Ngôn ngữ không hỗ trợ đứng trước: chọn ngôn ngữ hỗ trợ kế tiếp; không có thì vi.
        assertThat(body(exchange(MockServerHttpRequest.get("/api/v1/service2/data")
                .header(HttpHeaders.ACCEPT_LANGUAGE, "fr-FR, en;q=0.8")))).contains("Missing access token");
        assertThat(body(exchange(MockServerHttpRequest.get("/api/v1/service2/data")
                .header(HttpHeaders.ACCEPT_LANGUAGE, "ja")))).contains("Thiếu access token");
    }

    private MockServerWebExchange exchange(MockServerHttpRequest.BaseBuilder<?> request) {
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        filter.filter(exchange, ex -> Mono.empty()).block();
        return exchange;
    }

    private static String body(MockServerWebExchange exchange) {
        return exchange.getResponse().getBodyAsString().block();
    }

    private Result run(MockServerHttpRequest.BaseBuilder<?> request) {
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        AtomicReference<ServerHttpRequest> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex.getRequest());
            return Mono.empty();
        };
        filter.filter(exchange, chain).block();
        HttpStatus status = exchange.getResponse().getStatusCode() == null ? null
                : HttpStatus.valueOf(exchange.getResponse().getStatusCode().value());
        return new Result(forwarded.get(), status);
    }

    private static String token(String secret, String issuer, long ttlMillis) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .setSubject("user-123")
                .setIssuer(issuer)
                .claim("email", "a@b.vn")
                .claim("roles", List.of("USER", "ADMIN"))
                .setIssuedAt(new Date(now - 120_000))
                .setExpiration(new Date(now + ttlMillis))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
                .compact();
    }

    private record Result(ServerHttpRequest forwarded, HttpStatus status) {
    }
}
