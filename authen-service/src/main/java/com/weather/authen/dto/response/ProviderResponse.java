package com.weather.authen.dto.response;

/**
 * Nhà cung cấp SSO đang được cấu hình, FE dùng để hiển thị nút đăng nhập.
 */
public record ProviderResponse(
        String id,
        String name,
        String authorizationPath,
        boolean enabled
) {
}
