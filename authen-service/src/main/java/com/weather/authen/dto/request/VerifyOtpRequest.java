package com.weather.authen.dto.request;

import com.weather.authen.util.PhoneUtils;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * fullName chỉ dùng khi SĐT chưa có tài khoản (tự động đăng ký).
 */
public record VerifyOtpRequest(
        @NotBlank(message = "Vui lòng nhập số điện thoại")
        @Pattern(regexp = PhoneUtils.VN_PHONE_REGEX, message = "Số điện thoại không hợp lệ")
        String phone,

        @NotBlank(message = "Vui lòng nhập mã OTP")
        @Pattern(regexp = "^\\d{4,8}$", message = "Mã OTP không hợp lệ")
        String code,

        @Size(max = 150, message = "Họ tên tối đa 150 ký tự")
        String fullName
) {
}
