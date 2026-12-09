package com.weather.authen.repository;

import java.time.Instant;

/** Đổi mật khẩu nguyên tử trên user_credentials. */
public interface UserCredentialRepositoryCustom {

    /**
     * Compare-and-set: $set passwordHash, updatedAt chỉ khi hash hiện tại vẫn là {@code expectedHash}.
     *
     * @return false nếu không khớp (hash đã bị request khác đổi trong lúc kiểm tra, hoặc không còn bản ghi)
     */
    boolean updatePasswordHashIfMatches(String userId, String expectedHash, String newHash, Instant now);

    /**
     * Ghi một lần sai mật khẩu (tăng nguyên tử). Đủ {@code maxAttempts} lần liên tiếp thì khóa tới {@code lockUntil} và đếm lại
     * từ 0.
     *
     * @return true nếu lần sai này làm tài khoản bị khóa tạm
     */
    boolean recordFailedLogin(String userId, int maxAttempts, Instant lockUntil);

    /** Xóa bộ đếm sai mật khẩu và khóa tạm (sau khi đăng nhập đúng). */
    void clearFailedLogins(String userId);
}
