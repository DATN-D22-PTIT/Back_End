package com.weather.authen.dto.request;

import com.weather.authen.model.Role;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** Thay toàn bộ vai trò của người dùng (mã trùng được gộp). */
public record UpdateUserRolesRequest(
        @NotEmpty(message = "{admin.roles.required}")
        List<@NotNull(message = "{admin.roles.required}") Role> roles
) {
}
