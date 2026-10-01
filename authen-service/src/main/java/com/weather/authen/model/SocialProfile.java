package com.weather.authen.model;

/**
 * Thông tin định danh chuẩn hóa từ nhà cung cấp SSO (không phải @Document): security/OAuth2ProfileExtractor tạo từ thuộc tính
 * OAuth2, SocialLoginService dùng để tạo / liên kết tài khoản.
 *
 * @param emailVerified chỉ khi true mới được phép tự liên kết vào tài khoản đã có cùng email,
 *                      tránh chiếm đoạt tài khoản bằng email chưa xác thực.
 */
public record SocialProfile(AuthProvider provider, String providerUserId, String email,
                            boolean emailVerified, String fullName, String avatarUrl) {
}
