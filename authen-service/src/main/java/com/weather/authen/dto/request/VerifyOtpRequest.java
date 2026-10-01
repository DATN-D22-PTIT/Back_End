package com.weather.authen.dto.request;

import com.weather.authen.util.PhoneUtils;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * fullName chỉ dùng khi SĐT chưa có tài khoản (tự động đăng ký).
 */
public record VerifyOtpRequest(
        @NotBlank(message = "{auth.phone.required}")
        @Pattern(regexp = PhoneUtils.VN_PHONE_REGEX, message = "{auth.phone.invalid}")
        String phone,

        @NotBlank(message = "{auth.otpCode.required}")
        @Pattern(regexp = "^\\d{4,8}$", message = "{auth.otpCode.invalid}")
        String code,

        @Size(max = 150, message = "{auth.fullName.size}")
        String fullName
) {
}
