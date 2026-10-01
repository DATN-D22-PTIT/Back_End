package com.weather.gateway.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import com.weather.gateway.component.GatewayMessages;
import com.weather.gateway.config.GatewaySecurityProperties;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Xác thực JWT tập trung tại gateway. Request hợp lệ được chuyển tiếp kèm các header
 * X-User-Id / X-User-Email / X-User-Roles để service phía sau dùng mà không cần tự giải mã token.
 * Đường dẫn public: xác thực tùy chọn (có token hợp lệ thì gắn header, không có / sai thì là khách).
 * Header X-User-* do client tự gửi luôn bị xóa.
 */
@Component
public class JwtAuthGlobalFilter implements GlobalFilter, Ordered {

    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_USER_EMAIL = "X-User-Email";
    public static final String HEADER_USER_ROLES = "X-User-Roles";

    private static final String BEARER_PREFIX = "Bearer ";

    private final AntPathMatcher pathMatcher = new AntPathMatcher();
    private final GatewaySecurityProperties properties;
    private final SecretKey key;
    private final String issuer;
    private final GatewayMessages messages;

    public JwtAuthGlobalFilter(GatewaySecurityProperties properties,
                               @Value("${jwt.secret}") String secret,
                               @Value("${jwt.issuer:weather-forecast-authen}") String issuer,
                               GatewayMessages messages) {
        this.properties = properties;
        this.messages = messages;
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.issuer = issuer;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();

        // Không cho client tự gửi các header định danh nội bộ.
        ServerHttpRequest.Builder builder = request.mutate().headers(h -> {
            h.remove(HEADER_USER_ID);
            h.remove(HEADER_USER_EMAIL);
            h.remove(HEADER_USER_ROLES);
        });

        String path = request.getPath().value();
        String header = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        boolean hasBearer = header != null && header.startsWith(BEARER_PREFIX);

        if (HttpMethod.OPTIONS.equals(request.getMethod()) || isPublic(path)) {
            // Đường dẫn public: token hợp lệ thì vẫn gắn định danh (vd. lưu vị trí theo user),
            // token sai/hết hạn hoặc không có token thì coi là khách, không bao giờ trả 401.
            if (hasBearer && !HttpMethod.OPTIONS.equals(request.getMethod())) {
                Claims claims = parse(header);
                if (claims != null) {
                    addIdentity(builder, claims);
                }
            }
            return chain.filter(exchange.mutate().request(builder.build()).build());
        }

        if (!hasBearer) {
            return unauthorized(exchange, "gateway.token.missing");
        }
        Claims claims = parse(header);
        if (claims == null || !addIdentity(builder, claims)) {
            return unauthorized(exchange, "gateway.token.invalid");
        }
        return chain.filter(exchange.mutate().request(builder.build()).build());
    }

    /** Giải mã và kiểm tra chữ ký / issuer / hạn của access token; không hợp lệ thì trả null. */
    private Claims parse(String authorizationHeader) {
        try {
            return Jwts.parserBuilder()
                    .setSigningKey(key)
                    .requireIssuer(issuer)
                    .build()
                    .parseClaimsJws(authorizationHeader.substring(BEARER_PREFIX.length()).trim())
                    .getBody();
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }

    /** Gắn X-User-* từ claims; token không có subject thì không gắn và trả false. */
    private static boolean addIdentity(ServerHttpRequest.Builder builder, Claims claims) {
        if (claims.getSubject() == null || claims.getSubject().isBlank()) {
            return false;
        }
        Object rolesClaim = claims.get("roles");
        String roles = rolesClaim instanceof List<?> list
                ? String.join(",", list.stream().map(String::valueOf).toList())
                : "";
        Object email = claims.get("email");

        builder.header(HEADER_USER_ID, claims.getSubject())
                .header(HEADER_USER_ROLES, roles);
        if (email instanceof String e && !e.isBlank()) {
            builder.header(HEADER_USER_EMAIL, e);
        }
        return true;
    }

    private boolean isPublic(String path) {
        return properties.publicPaths().stream().anyMatch(p -> pathMatcher.match(p, path));
    }

    /** Trả 401 cùng định dạng ApiResponse: {success:false, code, message} với message theo Accept-Language. */
    private Mono<Void> unauthorized(ServerWebExchange exchange, String code) {
        String message = messages.get(exchange, code);
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"success\":false,\"code\":\"" + jsonEscape(code)
                + "\",\"message\":\"" + jsonEscape(message) + "\"}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    private static String jsonEscape(String v) {
        return v.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    @Override
    public int getOrder() {
        // Chạy sớm, trước khi route tới service phía sau.
        return -100;
    }
}
