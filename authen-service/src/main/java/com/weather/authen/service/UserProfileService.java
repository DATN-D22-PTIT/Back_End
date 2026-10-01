package com.weather.authen.service;

import com.weather.authen.dto.response.UserResponse;
import com.weather.authen.model.User;

/**
 * Dựng hồ sơ người dùng trả về client, dùng chung cho các API trả UserResponse và AuthResponse.
 */
public interface UserProfileService {

    /**
     * Hồ sơ của user kèm các nhà cung cấp SSO đã liên kết (social_accounts) và việc đã đặt mật khẩu hay chưa
     * (user_credentials).
     */
    UserResponse buildResponse(User user);
}
