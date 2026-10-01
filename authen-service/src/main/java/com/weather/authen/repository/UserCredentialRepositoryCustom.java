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
}
