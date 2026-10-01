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
     * (dấu hiệu bị đánh cắp) thì thu hồi toàn bộ phiên của người dùng đó.
     */
    AuthResponse refresh(String rawRefreshToken);

    /** Thu hồi một refresh token (đăng xuất phiên hiện tại). */
    void revoke(String rawRefreshToken);

    /** Thu hồi mọi refresh token còn hiệu lực của người dùng (đăng xuất mọi thiết bị). */
    void revokeAll(String userId);
}
