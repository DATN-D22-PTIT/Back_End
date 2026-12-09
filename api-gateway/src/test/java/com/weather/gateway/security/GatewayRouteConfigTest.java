package com.weather.gateway.security;

import com.weather.gateway.component.GatewayMessages;
import com.weather.gateway.config.GatewayI18nConfig;
import com.weather.gateway.config.GatewayI18nProperties;
import com.weather.gateway.config.GatewaySecurityProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.util.AntPathMatcher;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cấu hình route / đường dẫn public thật của gateway (config-service/src/main/resources/config/api-gateway/application.yml, bản
 * duy nhất khai báo route; application.yml của module chỉ import config server): /api/v1/notifications/** đi tới service1 và
 * KHÔNG public (bắt buộc access token, gateway gắn X-User-Id / X-User-Roles). GatewaySecurityProperties được Spring bind thật từ
 * file cấu hình (bắt lỗi binding chỉ lộ ra khi khởi động gateway).
 */
class GatewayRouteConfigTest {

    private static final String CONFIG = "../config-service/src/main/resources/config/api-gateway/application.yml";
    private static final String SECRET = "TEST_SECRET_KEY_FOR_GATEWAY_FILTER_AT_LEAST_32_BYTES_LONG";
    private static final String ISSUER = "weather-forecast-authen";
    private static final String NOTIFICATIONS = "/api/v1/notifications/**";

    private static Binder binder;
    private static GatewaySecurityProperties security;
    private static JwtAuthGlobalFilter filter;

    @BeforeAll
    static void load() throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader().load("api-gateway", new FileSystemResource(CONFIG));
        StandardEnvironment env = new StandardEnvironment();
        sources.forEach(env.getPropertySources()::addLast);
        binder = new Binder(ConfigurationPropertySources.get(env));
        new ApplicationContextRunner()
                .withInitializer(ctx -> sources.forEach(ctx.getEnvironment().getPropertySources()::addLast))
                .withUserConfiguration(SecurityPropertiesConfig.class)
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    security = ctx.getBean(GatewaySecurityProperties.class);
                });
        filter = new JwtAuthGlobalFilter(security, SECRET, false, ISSUER,
                new GatewayMessages(GatewayI18nConfig.createMessageSource(), new GatewayI18nProperties("vi", List.of("vi", "en"))));
    }

    @Test
    void notificationsRouteGoesToService1() {
        assertThat(routeUris(NOTIFICATIONS)).containsExactly("lb://SERVICE1");
    }

    @Test
    void protectedRoutesGoToTheirServices() {
        assertThat(routeUris("/api/v1/preferences/**")).containsExactly("lb://SERVICE1");
        assertThat(routeUris("/api/v1/simulation/**")).containsExactly("lb://SIMULATION-SERVICE");
        assertThat(routeUris("/api/v1/data/**")).containsExactly("lb://SIMULATION-SERVICE");
        AntPathMatcher matcher = new AntPathMatcher();
        for (String path : List.of("/api/v1/preferences", "/api/v1/simulation/scenarios", "/api/v1/data/models")) {
            assertThat(security.publicPaths()).noneMatch(p -> matcher.match(p, path));
        }
    }

    @Test
    void securityPropertiesBindFromConfig() {
        assertThat(security.publicPaths()).contains("/api/v1/auth/**", "/api/v1/map/**", "/api/v1/forecast/**");
        assertThat(security.selfAuthenticatedPaths()).containsExactly("/api/v1/auth/**");
    }

    @Test
    void notificationsAreNotPublic() {
        AntPathMatcher matcher = new AntPathMatcher();
        for (String path : List.of("/api/v1/notifications", "/api/v1/notifications/unread-count",
                "/api/v1/notifications/broadcast", "/api/v1/notifications/settings")) {
            assertThat(security.publicPaths()).noneMatch(p -> matcher.match(p, path));
        }
    }

    @Test
    void notificationsRequireTokenAndForwardIdentity() {
        Result missing = run(MockServerHttpRequest.get("/api/v1/notifications/unread-count").header("X-User-Id", "hacker"));
        assertThat(missing.status).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(missing.forwarded).isNull();

        Result invalid = run(MockServerHttpRequest.get("/api/v1/notifications").header(HttpHeaders.AUTHORIZATION, "Bearer abc"));
        assertThat(invalid.status).isEqualTo(HttpStatus.UNAUTHORIZED);

        Result ok = run(MockServerHttpRequest.post("/api/v1/notifications/broadcast").header("X-User-Roles", "ADMIN")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(List.of("USER"))));
        assertThat(ok.status).isNull();
        assertThat(ok.forwarded.getHeaders().get("X-User-Id")).containsExactly("user-123");
        // Vai trò lấy từ token, header client tự gửi bị xóa.
        assertThat(ok.forwarded.getHeaders().get("X-User-Roles")).containsExactly("USER");

        Result admin = run(MockServerHttpRequest.get("/api/v1/notifications/broadcasts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(List.of("USER", "ADMIN"))));
        assertThat(admin.forwarded.getHeaders().get("X-User-Roles")).containsExactly("USER,ADMIN");
    }

    private static List<String> routeUris(String pathPattern) {
        List<String> matches = new ArrayList<>();
        for (int i = 0; binder.bind("spring.cloud.gateway.routes[" + i + "].id", String.class).isBound(); i++) {
            String uri = binder.bind("spring.cloud.gateway.routes[" + i + "].uri", String.class).orElse("");
            List<String> predicates = binder.bind("spring.cloud.gateway.routes[" + i + "].predicates",
                    Bindable.listOf(String.class)).orElse(List.of());
            if (predicates.contains("Path=" + pathPattern)) {
                matches.add(uri);
            }
        }
        return matches;
    }

    private static Result run(MockServerHttpRequest.BaseBuilder<?> request) {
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

    private static String token(List<String> roles) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .setSubject("user-123")
                .setIssuer(ISSUER)
                .claim("roles", roles)
                .setIssuedAt(new Date(now - 60_000))
                .setExpiration(new Date(now + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
                .compact();
    }

    private record Result(ServerHttpRequest forwarded, HttpStatus status) {
    }

    @EnableConfigurationProperties(GatewaySecurityProperties.class)
    static class SecurityPropertiesConfig {
    }
}
