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
 * Refresh token dạng opaque. Chỉ lưu SHA-256 hash, không lưu token gốc.
 * TTL index ttl_refresh_expires tự xóa token khi quá expiresAt.
 */
@Document(collection = "refresh_tokens")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefreshToken {

    @Id
    private String id;

    private String userId;

    private String tokenHash;

    private Instant expiresAt;

    private boolean revoked;

    /** Thời điểm token bị đổi sang token mới (null nếu bị thu hồi do đăng xuất). */
    private Instant rotatedAt;

    private Instant createdAt;

    public boolean isUsable() {
        return !revoked && expiresAt.isAfter(Instant.now());
    }
}
