package com.weather.authen.dto.response;

import java.util.List;

/**
 * Vai trò kèm số người dùng và mã quyền, cùng danh mục quyền (ma trận tĩnh, FE dịch nhãn theo key / group).
 */
public record RolesResponse(
        List<RoleItem> roles,
        List<PermissionItem> permissions
) {

    /** Một vai trò: số người dùng đang có vai trò này và các mã quyền được cấp. */
    public record RoleItem(String role, long userCount, List<String> permissions) {
    }

    /** Một quyền: {@code guest} = khách (chưa đăng nhập) cũng dùng được. */
    public record PermissionItem(String key, String group, boolean guest) {
    }
}
