package com.weather.authen.dto.request;

import jakarta.validation.constraints.NotBlank;

/**
 * identifier có thể là email hoặc số điện thoại.
 */
public record LoginRequest(
        @NotBlank(message = "{auth.identifier.required}")
        String identifier,

        @NotBlank(message = "{auth.loginPassword.required}")
        String password
) {
}
