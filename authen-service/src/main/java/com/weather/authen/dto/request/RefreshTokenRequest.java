package com.weather.authen.dto.request;

import jakarta.validation.constraints.NotBlank;

public record RefreshTokenRequest(
        @NotBlank(message = "{auth.refreshToken.required}")
        String refreshToken
) {
}
