package com.weather.authen.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Đổi mật khẩu (UC6.2). currentPassword bỏ trống được khi tài khoản chưa có mật khẩu
 * (đăng ký qua Google/Microsoft/OTP) - khi đó là đặt mật khẩu lần đầu.
 */
public record ChangePasswordRequest(
        String currentPassword,

        @NotBlank(message = "{auth.newPassword.required}")
        @Size(min = 8, max = 64, message = "{auth.password.size}")
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "{auth.password.pattern}")
        String newPassword,

        @NotBlank(message = "{auth.confirmNewPassword.required}")
        String confirmPassword
) {
}
