package com.weather.authen.controller;

import com.weather.authen.config.SecurityConfig;
import com.weather.authen.dto.request.CreateUserRequest;
import com.weather.authen.dto.request.UpdateUserRolesRequest;
import com.weather.authen.dto.request.UpdateUserStatusRequest;
import com.weather.authen.dto.response.AdminStatsResponse;
import com.weather.authen.dto.response.AdminUserResponse;
import com.weather.authen.dto.response.AuditLogResponse;
import com.weather.authen.dto.response.PageResponse;
import com.weather.authen.dto.response.RolesResponse;
import com.weather.authen.model.AuditAction;
import com.weather.authen.model.AuditResult;
import com.weather.authen.model.Role;
import com.weather.authen.model.UserStatus;
import com.weather.authen.service.AdminUserService;
import com.weather.authen.service.AuditLogService;
import com.weather.commons.dto.ApiResponse;
import com.weather.commons.i18n.Messages;
import com.weather.security.jwt.JwtUserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API quản trị (chỉ ADMIN đang hoạt động, xem SecurityConfig / AdminAuthorizationManager): người dùng, thống kê,
 * vai trò & quyền, nhật ký.
 */
@RestController
@RequestMapping(SecurityConfig.ADMIN_BASE)
@RequiredArgsConstructor
public class AdminController {

    private final AdminUserService adminUserService;
    private final AuditLogService auditLogService;
    private final Messages messages;

    @GetMapping("/users")
    public ApiResponse<PageResponse<AdminUserResponse>> users(@RequestParam(required = false) String q,
                                                              @RequestParam(required = false) Role role,
                                                              @RequestParam(required = false) UserStatus status,
                                                              @RequestParam(defaultValue = "0") int page,
                                                              @RequestParam(required = false) Integer size,
                                                              @RequestParam(required = false) String sort) {
        return ApiResponse.ok(adminUserService.listUsers(q, role, status, page, size, sort));
    }

    @GetMapping("/users/{id}")
    public ApiResponse<AdminUserResponse> user(@PathVariable String id) {
        return ApiResponse.ok(adminUserService.getUser(id));
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AdminUserResponse> createUser(@AuthenticationPrincipal JwtUserPrincipal principal,
                                                     @Valid @RequestBody CreateUserRequest request) {
        return ok("admin.user.created", adminUserService.createUser(principal.userId(), request));
    }

    @PutMapping("/users/{id}/roles")
    public ApiResponse<AdminUserResponse> updateRoles(@AuthenticationPrincipal JwtUserPrincipal principal,
                                                      @PathVariable String id,
                                                      @Valid @RequestBody UpdateUserRolesRequest request) {
        return ok("admin.user.rolesUpdated", adminUserService.updateRoles(principal.userId(), id, request));
    }

    @PutMapping("/users/{id}/status")
    public ApiResponse<AdminUserResponse> updateStatus(@AuthenticationPrincipal JwtUserPrincipal principal,
                                                       @PathVariable String id,
                                                       @Valid @RequestBody UpdateUserStatusRequest request) {
        String code = request.status() == UserStatus.LOCKED ? "admin.user.locked" : "admin.user.unlocked";
        return ok(code, adminUserService.updateStatus(principal.userId(), id, request));
    }

    @GetMapping("/stats")
    public ApiResponse<AdminStatsResponse> stats() {
        return ApiResponse.ok(adminUserService.stats());
    }

    @GetMapping("/roles")
    public ApiResponse<RolesResponse> roles() {
        return ApiResponse.ok(adminUserService.roles());
    }

    @GetMapping("/audit-logs")
    public ApiResponse<PageResponse<AuditLogResponse>> auditLogs(@RequestParam(required = false) AuditAction action,
                                                                 @RequestParam(required = false) AuditResult result,
                                                                 @RequestParam(required = false) String userId,
                                                                 @RequestParam(required = false) String q,
                                                                 @RequestParam(required = false) String from,
                                                                 @RequestParam(required = false) String to,
                                                                 @RequestParam(defaultValue = "0") int page,
                                                                 @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(auditLogService.search(action, result, userId, q, from, to, page, size));
    }

    /** Response thành công kèm mã message và nội dung đã dịch theo Accept-Language. */
    private <T> ApiResponse<T> ok(String code, T data) {
        return ApiResponse.ok(code, messages.get(code), data);
    }
}
