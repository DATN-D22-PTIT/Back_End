package com.weather.authen.service;

import com.weather.authen.dto.request.GoogleTokenLoginRequest;
import com.weather.authen.dto.response.AuthResponse;

/**
 * Đăng nhập Google từ app mobile bằng Google ID token (luồng web dùng chuyển hướng OAuth2 /oauth2/authorization/google).
 */
public interface GoogleTokenLoginService {

    /**
     * Kiểm tra ID token (chữ ký Google, iss, aud thuộc client ID được phép, còn hạn) rồi đăng nhập như SSO trên web: tạo tài
     * khoản mới (USER) hoặc liên kết vào tài khoản cùng email đã xác thực, chặn tài khoản bị khóa, ghi nhật ký LOGIN.
     *
     * @return cặp token của hệ thống, giống POST /api/v1/auth/login
     * @throws com.weather.commons.exception.AppException 401 auth.google.idTokenInvalid (token sai / hết hạn / không dành
     *         cho app này), 503 auth.google.notConfigured (chưa cấu hình client ID), 503 auth.google.unavailable (không tải
     *         được khóa công khai của Google), 403 auth.account.locked
     */
    AuthResponse login(GoogleTokenLoginRequest request);
}
