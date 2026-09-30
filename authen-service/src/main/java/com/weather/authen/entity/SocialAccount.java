package com.weather.authen.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Liên kết giữa người dùng và tài khoản Google / Microsoft. Unique theo (provider, providerUserId).
 */
@Document(collection = "social_accounts")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SocialAccount {

    @Id
    private String id;

    private String userId;

    private AuthProvider provider;

    private String providerUserId;

    private String email;

    private Instant createdAt;

    private Instant lastLoginAt;
}
