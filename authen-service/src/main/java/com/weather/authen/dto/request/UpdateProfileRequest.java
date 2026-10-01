package com.weather.authen.dto.request;

import com.weather.authen.util.PhoneUtils;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Cập nhật hồ sơ cá nhân (UC6.1). Email không đổi được qua API này. */
public record UpdateProfileRequest(
        @NotBlank(message = "{auth.fullName.required}")
        @Size(max = 150, message = "{auth.fullName.size}")
        String fullName,

        @Pattern(regexp = "^$|" + PhoneUtils.VN_PHONE_REGEX, message = "{auth.phone.invalid}")
        String phone,

        @Size(max = 255, message = "{auth.organization.size}")
        String organization
) {
}
