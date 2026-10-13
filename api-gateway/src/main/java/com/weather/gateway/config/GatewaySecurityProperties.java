package com.weather.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * publicPaths: không bắt buộc access token. selfAuthenticatedPaths (con của publicPaths): service phía sau tự kiểm tra token
 * (authen-service), gateway không trả lỗi token hết hạn cho các đường dẫn này (vd. đăng nhập lại khi còn giữ token cũ).
 */
@ConfigurationProperties(prefix = "gateway.security")
public record GatewaySecurityProperties(List<String> publicPaths, List<String> selfAuthenticatedPaths) {

    public GatewaySecurityProperties {
        publicPaths = publicPaths == null ? List.of() : List.copyOf(publicPaths);
        selfAuthenticatedPaths = selfAuthenticatedPaths == null ? List.of() : List.copyOf(selfAuthenticatedPaths);
    }

    public GatewaySecurityProperties(List<String> publicPaths) {
        this(publicPaths, List.of());
    }
}
