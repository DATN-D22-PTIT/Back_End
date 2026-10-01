package com.weather.authen.dto.request;

import com.weather.authen.util.PhoneUtils;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record SendOtpRequest(
        @NotBlank(message = "{auth.phone.required}")
        @Pattern(regexp = PhoneUtils.VN_PHONE_REGEX, message = "{auth.phone.invalid}")
        String phone
) {
}
