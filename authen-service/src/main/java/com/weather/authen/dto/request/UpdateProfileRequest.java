package com.weather.authen.dto.request;

import com.weather.authen.util.PhoneUtils;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Cập nhật hồ sơ cá nhân (UC6.1). Email không đổi được qua API này. */
public record UpdateProfileRequest(
        @NotBlank(message = "Họ tên không được để trống")
        @Size(max = 150, message = "Họ tên tối đa 150 ký tự")
        String fullName,

        @Pattern(regexp = "^$|" + PhoneUtils.VN_PHONE_REGEX, message = "Số điện thoại không hợp lệ")
        String phone,

        @Size(max = 255, message = "Đơn vị công tác tối đa 255 ký tự")
        String organization
) {
}
