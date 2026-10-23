package com.weather.authen.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Đăng nhập Google từ app mobile: {@code idToken} là Google ID token (JWT) app lấy được từ Google Sign-In trên thiết bị
 * (Android: Credential Manager với serverClientId = client ID Web; iOS: GoogleSignIn).
 */
public record GoogleTokenLoginRequest(
        @NotBlank(message = "{auth.google.idTokenRequired}")
        @Size(max = 8192, message = "{auth.google.idTokenInvalid}")
        String idToken
) {
}
