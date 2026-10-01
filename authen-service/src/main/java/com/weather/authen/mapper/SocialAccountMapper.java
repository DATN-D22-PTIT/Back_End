package com.weather.authen.mapper;

import com.weather.authen.model.SocialAccount;
import com.weather.authen.model.SocialProfile;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Chuyển đổi hồ sơ SSO -> SocialAccount (social_accounts). Chỉ chuyển đổi dữ liệu, không truy cập DB. */
@Component
public class SocialAccountMapper {

    /**
     * Liên kết mới giữa user và tài khoản của nhà cung cấp SSO.
     *
     * @param email email đã chuẩn hóa (chữ thường) hoặc null
     */
    public SocialAccount toNewAccount(SocialProfile profile, String userId, String email, Instant now) {
        return SocialAccount.builder()
                .userId(userId)
                .provider(profile.provider())
                .providerUserId(profile.providerUserId())
                .email(email)
                .createdAt(now)
                .lastLoginAt(now)
                .build();
    }
}
