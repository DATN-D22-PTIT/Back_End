package com.weather.authen.dto.request;

import com.weather.authen.util.PhoneUtils;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "{auth.fullName.required}")
        @Size(max = 150, message = "{auth.fullName.size}")
        String fullName,

        @NotBlank(message = "{auth.email.required}")
        @Email(message = "{auth.email.invalid}")
        @Size(max = 150, message = "{auth.email.size}")
        String email,

        @Pattern(regexp = "^$|" + PhoneUtils.VN_PHONE_REGEX, message = "{auth.phone.invalid}")
        String phone,

        @NotBlank(message = "{auth.password.required}")
        @Size(min = 8, max = 64, message = "{auth.password.size}")
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "{auth.password.pattern}")
        String password,

        @NotBlank(message = "{auth.confirmPassword.required}")
        String confirmPassword,

        @Size(max = 255, message = "{auth.organization.size}")
        String organization
) {
}
