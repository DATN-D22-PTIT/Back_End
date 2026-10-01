package com.weather.authen.repository;

import java.time.Instant;

/** Cập nhật từng trường ($set) trên social_accounts. */
public interface SocialAccountRepositoryCustom {

    /** $set lastLoginAt và userId (liên kết có thể vừa được trỏ sang user khác) sau mỗi lần đăng nhập SSO. */
    void recordLogin(String accountId, String userId, Instant now);
}
