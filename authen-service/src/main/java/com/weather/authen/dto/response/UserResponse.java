package com.weather.authen.dto.response;

import java.time.Instant;
import java.util.List;

public record UserResponse(
        String id,
        String fullName,
        String email,
        String phone,
        String organization,
        String avatarUrl,
        boolean emailVerified,
        boolean phoneVerified,
        List<String> roles,
        List<String> linkedProviders,
        boolean hasPassword,
        Instant createdAt
) {
}
