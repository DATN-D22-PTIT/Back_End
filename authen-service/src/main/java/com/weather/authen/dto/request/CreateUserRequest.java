package com.weather.authen.dto.request;

import com.weather.authen.model.Role;
import com.weather.authen.util.PhoneUtils;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Quản trị viên tạo tài khoản. Cần ít nhất email hoặc SĐT (service kiểm tra); mật khẩu cùng quy tắc với đăng ký.
 */
public record CreateUserRequest(
        @NotBlank(message = "{auth.fullName.required}")
        @Size(max = 150, message = "{auth.fullName.size}")
        String fullName,

        @Email(message = "{auth.email.invalid}")
        @Size(max = 150, message = "{auth.email.size}")
        String email,

        @Pattern(regexp = "^$|" + PhoneUtils.VN_PHONE_REGEX, message = "{auth.phone.invalid}")
        String phone,

        @Size(max = 255, message = "{auth.organization.size}")
        String organization,

        @NotEmpty(message = "{admin.roles.required}")
        List<@NotNull(message = "{admin.roles.required}") Role> roles,

        @NotBlank(message = "{auth.password.required}")
        @Size(min = 8, max = 64, message = "{auth.password.size}")
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "{auth.password.pattern}")
        String password
) {
}
