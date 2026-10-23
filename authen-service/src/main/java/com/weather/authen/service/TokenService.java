package com.weather.authen.service;

import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.model.User;

/**
 * Cấp access token (JWT) + refresh token (opaque, xoay vòng mỗi lần dùng).
 */
public interface TokenService {

    /** Cấp cặp access token + refresh token mới cho người dùng. */
    AuthResponse issueTokens(User user);

    /**
     * Đổi refresh token cũ lấy cặp token mới. Nếu phát hiện token đã bị thu hồi được dùng lại
     * (dấu hiệu bị đánh cắp) thì thu hồi toàn bộ phiên của người dùng đó. Tài khoản bị khóa → 401 auth.account.locked
     * (kể cả khi token đã bị thu hồi lúc khóa).
     */
    AuthResponse refresh(String rawRefreshToken);

    /** Đăng xuất phiên hiện tại: thu hồi refresh token và ghi nhật ký LOGOUT (nếu token tồn tại). */
    void revoke(String rawRefreshToken);

    /** Thu hồi mọi refresh token còn hiệu lực của người dùng (không ghi nhật ký; dùng khi đổi mật khẩu, khóa...). */
    void revokeAll(String userId);

    /** Đăng xuất khỏi mọi thiết bị: {@link #revokeAll(String)} và ghi nhật ký LOGOUT (allDevices = true). */
    void logoutAll(String userId);
}
