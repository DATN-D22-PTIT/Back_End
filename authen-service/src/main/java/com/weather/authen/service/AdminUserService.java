package com.weather.authen.service;

import com.weather.authen.dto.request.CreateUserRequest;
import com.weather.authen.dto.request.UpdateUserRolesRequest;
import com.weather.authen.dto.request.UpdateUserStatusRequest;
import com.weather.authen.dto.response.AdminStatsResponse;
import com.weather.authen.dto.response.AdminUserResponse;
import com.weather.authen.dto.response.PageResponse;
import com.weather.authen.dto.response.RolesResponse;
import com.weather.authen.model.Role;
import com.weather.authen.model.UserStatus;

/**
 * Quản trị người dùng (chỉ ADMIN): danh sách, chi tiết, tạo, đổi vai trò, khóa / mở khóa, thống kê, vai trò & quyền.
 * Mọi thay đổi được ghi nhật ký (ROLE_CHANGE, USER_LOCK, USER_UNLOCK, USER_CREATE), kể cả lần bị từ chối do quy tắc an toàn.
 */
public interface AdminUserService {

    /**
     * true nếu user tồn tại, ACTIVE và có vai trò ADMIN trong DB (không chỉ trong JWT): quyền bị gỡ / tài khoản bị khóa
     * có hiệu lực ngay với API quản trị dù access token cũ chưa hết hạn.
     */
    boolean isActiveAdmin(String userId);

    /**
     * Danh sách người dùng. {@code q}: một phần họ tên (không phân biệt dấu), email, SĐT hoặc id; {@code sort}:
     * "field,asc|desc" với field thuộc createdAt, lastLoginAt, fullName, email, status (mặc định createdAt,desc), sai →
     * 400 admin.sort.invalid. {@code page} / {@code size} như {@link AuditLogService#search}.
     */
    PageResponse<AdminUserResponse> listUsers(String q, Role role, UserStatus status, int page, Integer size,
                                              String sort);

    /** Chi tiết một người dùng; không có → 404 auth.user.notFound. */
    AdminUserResponse getUser(String userId);

    /**
     * Tạo tài khoản (mật khẩu, vai trò do quản trị viên chọn). Không có email lẫn SĐT → 400
     * admin.user.identifierRequired; trùng → 409 auth.email.exists / auth.phone.exists.
     */
    AdminUserResponse createUser(String adminId, CreateUserRequest request);

    /**
     * Thay toàn bộ vai trò. Không được bỏ ADMIN của chính mình (400 admin.self.adminRemoval); hệ thống phải còn ít nhất
     * một ADMIN đang hoạt động (409 admin.lastAdmin). Vai trò giữ nguyên thì giữ assignedAt / assignedBy cũ.
     */
    AdminUserResponse updateRoles(String adminId, String userId, UpdateUserRolesRequest request);

    /**
     * Khóa / mở khóa. Không được tự khóa (400 admin.self.lock); phải còn ít nhất một ADMIN đang hoạt động (409
     * admin.lastAdmin). Khóa thì thu hồi mọi refresh token; đăng nhập / làm mới token của tài khoản bị khóa trả 401
     * auth.account.locked. Trạng thái không đổi thì không ghi gì.
     */
    AdminUserResponse updateStatus(String adminId, String userId, UpdateUserStatusRequest request);

    /** Tổng số, theo vai trò, theo trạng thái, số tạo mới / đăng nhập trong cửa sổ cấu hình. */
    AdminStatsResponse stats();

    /** Vai trò kèm số người dùng và mã quyền + danh mục quyền (ma trận tĩnh {@link com.weather.authen.model.Permission}). */
    RolesResponse roles();
}
