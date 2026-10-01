package com.weather.authen.repository;

import com.weather.authen.model.User;

import java.time.Instant;
import java.util.Optional;

/**
 * Cập nhật từng trường ($set) trên một document users, không ghi đè thay đổi đồng thời của các trường khác.
 */
public interface UserRepositoryCustom {

    /** $set lastLoginAt sau khi đăng nhập bằng mật khẩu thành công. */
    void updateLastLoginAt(String userId, Instant at);

    /**
     * $set fullName, phone, organization, updatedAt (thêm phoneVerified = false khi {@code resetPhoneVerified}) rồi trả
     * document sau cập nhật; rỗng nếu không có user. Trùng SĐT với user khác (unique index) ném DuplicateKeyException.
     */
    Optional<User> updateProfile(String userId, String fullName, String phone, String organization,
                                 boolean resetPhoneVerified, Instant now);

    /** $set phoneVerified = true, lastLoginAt, updatedAt sau khi xác thực OTP thành công. */
    void markPhoneVerifiedLogin(String userId, Instant now);

    /**
     * $set lastLoginAt, updatedAt sau khi đăng nhập SSO; thêm avatarUrl nếu khác null và emailVerified = true nếu
     * {@code emailVerified}.
     */
    void recordSocialLogin(String userId, Instant now, String avatarUrl, boolean emailVerified);
}
