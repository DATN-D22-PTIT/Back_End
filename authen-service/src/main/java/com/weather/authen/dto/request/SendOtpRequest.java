package com.weather.authen.dto.request;

import com.weather.authen.util.PhoneUtils;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record SendOtpRequest(
        @NotBlank(message = "Vui lòng nhập số điện thoại")
        @Pattern(regexp = PhoneUtils.VN_PHONE_REGEX, message = "Số điện thoại không hợp lệ")
        String phone
) {
}
