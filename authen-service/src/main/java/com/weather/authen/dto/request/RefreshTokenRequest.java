package com.weather.authen.dto.request;

import jakarta.validation.constraints.NotBlank;

public record RefreshTokenRequest(
        @NotBlank(message = "Thiếu refresh token")
        String refreshToken
) {
}
