package com.weather.authen.service;

import com.weather.authen.dto.request.ChangePasswordRequest;
import com.weather.authen.dto.request.LoginRequest;
import com.weather.authen.dto.request.RegisterRequest;
import com.weather.authen.dto.request.UpdateProfileRequest;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.dto.response.UserResponse;

/**
 * Đăng ký, đăng nhập bằng email/số điện thoại + mật khẩu, cập nhật hồ sơ và đổi mật khẩu.
 */
public interface AuthService {

    /** Đăng ký tài khoản mới bằng email (+ SĐT tùy chọn) và mật khẩu, trả về cặp token. */
    AuthResponse register(RegisterRequest req);

    /** Đăng nhập bằng email hoặc số điện thoại + mật khẩu, trả về cặp token. */
    AuthResponse login(LoginRequest req);

    /** Lấy hồ sơ của người dùng theo id. */
    UserResponse getProfile(String userId);

    /** Cập nhật hồ sơ (họ tên, SĐT, tổ chức); đổi SĐT thì SĐT mới phải xác thực lại qua OTP. */
    UserResponse updateProfile(String userId, UpdateProfileRequest req);

    /**
     * Đổi mật khẩu, hoặc đặt mật khẩu lần đầu cho tài khoản SSO/OTP.
     * Thu hồi mọi phiên cũ và cấp cặp token mới để thiết bị hiện tại vẫn đăng nhập.
     */
    AuthResponse changePassword(String userId, ChangePasswordRequest req);
}
