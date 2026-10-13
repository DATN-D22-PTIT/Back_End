package com.weather.authen.service.impl;

import com.weather.authen.config.AppProperties;
import com.weather.authen.constant.AuditKeys;
import com.weather.authen.dto.request.CreateUserRequest;
import com.weather.authen.dto.request.UpdateUserRolesRequest;
import com.weather.authen.dto.request.UpdateUserStatusRequest;
import com.weather.authen.dto.response.AdminStatsResponse;
import com.weather.authen.dto.response.AdminUserResponse;
import com.weather.authen.dto.response.PageResponse;
import com.weather.authen.dto.response.RolesResponse;
import com.weather.authen.mapper.UserMapper;
import com.weather.authen.model.AuditAction;
import com.weather.authen.model.AuditEvent;
import com.weather.authen.model.Permission;
import com.weather.authen.model.Role;
import com.weather.authen.model.SocialAccount;
import com.weather.authen.model.User;
import com.weather.authen.model.UserCredential;
import com.weather.authen.model.UserRole;
import com.weather.authen.model.UserStatus;
import com.weather.authen.repository.SocialAccountRepository;
import com.weather.authen.repository.UserCredentialRepository;
import com.weather.authen.repository.UserRepository;
import com.weather.authen.repository.UserRepositoryCustom.UserFilter;
import com.weather.authen.repository.UserRepositoryCustom.UserStats;
import com.weather.authen.service.AdminUserService;
import com.weather.authen.service.AuditLogService;
import com.weather.authen.service.TokenService;
import com.weather.authen.util.MongoErrorUtils;
import com.weather.authen.util.PagingUtils;
import com.weather.authen.util.PhoneUtils;
import com.weather.commons.exception.AppException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.weather.authen.util.AuditUtils.details;

/**
 * Quản trị người dùng.
 * <p>
 * Quy tắc an toàn: không tự khóa / tự bỏ ADMIN của mình; luôn còn ít nhất một ADMIN đang hoạt động. MongoDB standalone
 * không có transaction nên quy tắc "còn ít nhất một ADMIN" được kiểm tra trước khi ghi và kiểm tra lại sau khi ghi
 * (thao tác đồng thời làm hệ thống hết ADMIN thì hoàn tác thay đổi vừa ghi).
 */
@Service
@RequiredArgsConstructor
public class AdminUserServiceImpl implements AdminUserService {

    private static final String USER_NOT_FOUND = "auth.user.notFound";
    private static final String LAST_ADMIN = "admin.lastAdmin";
    /** Trường được phép sắp xếp (tên tham số = tên trường của users). */
    private static final Set<String> SORT_FIELDS = Set.of("createdAt", "lastLoginAt", "fullName", "email", "status");
    private static final String DEFAULT_SORT_FIELD = "createdAt";
    private static final String ID_FIELD = "_id";

    private final UserRepository userRepository;
    private final UserCredentialRepository credentialRepository;
    private final SocialAccountRepository socialAccountRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final AuditLogService auditLogService;
    private final UserMapper userMapper;
    private final AppProperties appProperties;

    @Override
    public boolean isActiveAdmin(String userId) {
        return userId != null && userRepository.isActiveWithRole(userId, Role.ADMIN);
    }

    // ---------- Danh sách / chi tiết ----------

    @Override
    public PageResponse<AdminUserResponse> listUsers(String q, Role role, UserStatus status, int page, Integer size,
                                                     String sort) {
        AppProperties.Admin cfg = appProperties.getAdmin();
        int pageNumber = PagingUtils.page(page);
        int pageSize = PagingUtils.size(size, cfg.getDefaultPageSize(), cfg.getMaxPageSize());
        String query = StringUtils.hasText(q) ? truncate(q.trim(), cfg.getMaxQueryLength()) : null;

        Page<User> found = userRepository.search(new UserFilter(query, role, status),
                PageRequest.of(pageNumber, pageSize, parseSort(sort)));
        List<User> users = found.getContent();
        Map<String, List<SocialAccount>> linked = users.isEmpty() ? Map.of()
                : socialAccountRepository.findByUserIdIn(users.stream().map(User::getId).toList()).stream()
                .collect(Collectors.groupingBy(SocialAccount::getUserId));
        List<AdminUserResponse> items = users.stream()
                .map(u -> userMapper.toAdminResponse(u, linked.getOrDefault(u.getId(), List.of())))
                .toList();
        return new PageResponse<>(items, pageNumber, pageSize, found.getTotalElements());
    }

    /** "field,asc|desc" -> Sort (kèm _id giảm dần để phân trang ổn định); trống -> createdAt giảm dần. */
    private static Sort parseSort(String sort) {
        if (!StringUtils.hasText(sort)) {
            return Sort.by(Sort.Direction.DESC, DEFAULT_SORT_FIELD, ID_FIELD);
        }
        String[] parts = sort.split(",");
        String field = parts[0].trim();
        Sort.Direction direction = Sort.Direction.ASC;
        if (parts.length > 1) {
            direction = Sort.Direction.fromOptionalString(parts[1].trim()).orElse(null);
        }
        if (!SORT_FIELDS.contains(field) || direction == null || parts.length > 2) {
            throw AppException.badRequest("admin.sort.invalid", sort.trim());
        }
        return Sort.by(direction, field).and(Sort.by(Sort.Direction.DESC, ID_FIELD));
    }

    @Override
    public AdminUserResponse getUser(String userId) {
        return toResponse(findUser(userId));
    }

    // ---------- Tạo người dùng ----------

    @Override
    public AdminUserResponse createUser(String adminId, CreateUserRequest req) {
        String email = StringUtils.hasText(req.email()) ? req.email().trim().toLowerCase() : null;
        String phone = PhoneUtils.normalize(req.phone());
        if (email == null && phone == null) {
            throw AppException.badRequest("admin.user.identifierRequired");
        }
        if (email != null && userRepository.existsByEmail(email)) {
            throw AppException.conflict(MongoErrorUtils.EMAIL_IN_USE);
        }
        if (phone != null && userRepository.existsByPhone(phone)) {
            throw AppException.conflict(MongoErrorUtils.PHONE_IN_USE);
        }

        String passwordHash = passwordEncoder.encode(req.password());
        Instant now = Instant.now();
        User user = userMapper.toNewAdminUser(req, email, phone, new LinkedHashSet<>(req.roles()), adminId, now);
        try {
            user = userRepository.insert(user);
        } catch (DuplicateKeyException e) {
            throw MongoErrorUtils.userConflict(e);
        }
        try {
            credentialRepository.insert(UserCredential.builder()
                    .userId(user.getId())
                    .passwordHash(passwordHash)
                    .updatedAt(now)
                    .build());
        } catch (RuntimeException e) {
            // Bù trừ thủ công thay cho rollback: không để lại user không có mật khẩu.
            userRepository.deleteById(user.getId());
            throw e;
        }

        auditLogService.record(AuditEvent.builder()
                .userId(adminId)
                .action(AuditAction.USER_CREATE)
                .targetUser(user)
                .success()
                .after(details(AuditKeys.FULL_NAME, user.getFullName(), AuditKeys.EMAIL, email,
                        AuditKeys.PHONE, phone, AuditKeys.ROLES, user.roleNames()))
                .build());
        return toResponse(user);
    }

    // ---------- Vai trò ----------

    @Override
    public AdminUserResponse updateRoles(String adminId, String userId, UpdateUserRolesRequest req) {
        User target = findUser(userId);
        Set<Role> newRoles = new LinkedHashSet<>(req.roles());
        List<String> before = target.roleNames();
        List<String> after = newRoles.stream().map(Role::name).distinct().sorted().toList();
        AuditEvent.AuditEventBuilder audit = AuditEvent.builder()
                .userId(adminId)
                .action(AuditAction.ROLE_CHANGE)
                .targetUser(target)
                .before(details(AuditKeys.ROLES, before))
                .after(details(AuditKeys.ROLES, after));

        if (before.equals(after)) {
            return toResponse(target);
        }
        boolean removesAdmin = target.hasRole(Role.ADMIN) && !newRoles.contains(Role.ADMIN);
        if (removesAdmin && target.getId().equals(adminId)) {
            throw rejected(audit, AppException.badRequest("admin.self.adminRemoval"));
        }
        boolean removesActiveAdmin = removesAdmin && target.getStatus() == UserStatus.ACTIVE;
        if (removesActiveAdmin && userRepository.countActiveWithRole(Role.ADMIN) <= 1) {
            throw rejected(audit, AppException.conflict(LAST_ADMIN));
        }

        Instant now = Instant.now();
        User updated = userRepository.updateRoles(userId, mergeRoles(target, newRoles, adminId, now), now)
                .orElseThrow(() -> AppException.notFound(USER_NOT_FOUND));
        if (removesActiveAdmin && userRepository.countActiveWithRole(Role.ADMIN) == 0) {
            // Thao tác đồng thời đã gỡ ADMIN cuối cùng: trả lại vai trò cũ.
            userRepository.updateRoles(userId, target.getRoles(), Instant.now());
            throw rejected(audit, AppException.conflict(LAST_ADMIN));
        }

        auditLogService.record(audit.success().build());
        return toResponse(updated);
    }

    /** Giữ assignedAt / assignedBy của vai trò không đổi; vai trò mới gán bởi {@code adminId} lúc {@code now}. */
    private static List<UserRole> mergeRoles(User target, Set<Role> newRoles, String adminId, Instant now) {
        Map<Role, UserRole> current = target.getRoles() == null ? Map.of()
                : target.getRoles().stream().collect(Collectors.toMap(UserRole::getRole, Function.identity(),
                (a, b) -> a, LinkedHashMap::new));
        List<UserRole> result = new ArrayList<>();
        for (Role role : newRoles) {
            UserRole kept = current.get(role);
            result.add(kept != null ? kept
                    : UserRole.builder().role(role).assignedAt(now).assignedBy(adminId).build());
        }
        return result;
    }

    // ---------- Khóa / mở khóa ----------

    @Override
    public AdminUserResponse updateStatus(String adminId, String userId, UpdateUserStatusRequest req) {
        AppProperties.Admin cfg = appProperties.getAdmin();
        String reason = StringUtils.hasText(req.reason()) ? req.reason().trim() : null;
        if (reason != null && reason.length() > cfg.getMaxLockReasonLength()) {
            throw AppException.badRequest("admin.reason.size", cfg.getMaxLockReasonLength());
        }
        User target = findUser(userId);
        UserStatus newStatus = req.status();
        if (target.getStatus() == newStatus) {
            return toResponse(target);
        }
        boolean locking = newStatus == UserStatus.LOCKED;
        AuditEvent.AuditEventBuilder audit = AuditEvent.builder()
                .userId(adminId)
                .action(locking ? AuditAction.USER_LOCK : AuditAction.USER_UNLOCK)
                .targetUser(target)
                .before(details(AuditKeys.STATUS, statusName(target.getStatus())))
                .after(details(AuditKeys.STATUS, newStatus.name(), AuditKeys.REASON, reason));

        if (locking && target.getId().equals(adminId)) {
            throw rejected(audit, AppException.badRequest("admin.self.lock"));
        }
        boolean locksActiveAdmin = locking && target.getStatus() == UserStatus.ACTIVE && target.hasRole(Role.ADMIN);
        if (locksActiveAdmin && userRepository.countActiveWithRole(Role.ADMIN) <= 1) {
            throw rejected(audit, AppException.conflict(LAST_ADMIN));
        }

        Instant now = Instant.now();
        User updated = userRepository.updateStatus(userId, newStatus, reason, adminId, now)
                .orElseThrow(() -> AppException.notFound(USER_NOT_FOUND));
        if (locksActiveAdmin && userRepository.countActiveWithRole(Role.ADMIN) == 0) {
            // Thao tác đồng thời đã khóa ADMIN cuối cùng: mở lại tài khoản vừa khóa.
            userRepository.updateStatus(userId, UserStatus.ACTIVE, null, adminId, Instant.now());
            throw rejected(audit, AppException.conflict(LAST_ADMIN));
        }
        if (locking) {
            // Chặn làm mới token ngay: mọi phiên của tài khoản bị khóa phải đăng nhập lại (và sẽ bị từ chối).
            tokenService.revokeAll(userId);
        }

        auditLogService.record(audit.success().build());
        return toResponse(updated);
    }

    // ---------- Thống kê / vai trò ----------

    @Override
    public AdminStatsResponse stats() {
        AppProperties.Admin cfg = appProperties.getAdmin();
        Instant now = Instant.now();
        UserStats s = userRepository.stats(now.minus(cfg.getNewUsersWindow()), now.minus(cfg.getActiveUsersWindow()));
        return new AdminStatsResponse(
                s.total(),
                withAllKeys(Arrays.stream(Role.values()).map(Role::name).toList(), s.byRole()),
                withAllKeys(Arrays.stream(UserStatus.values()).map(UserStatus::name).toList(), s.byStatus()),
                s.createdSince(),
                s.activeSince());
    }

    @Override
    public RolesResponse roles() {
        Map<String, Long> counts = userRepository.countByRole();
        List<RolesResponse.RoleItem> roles = Arrays.stream(Role.values())
                .map(r -> new RolesResponse.RoleItem(r.name(), counts.getOrDefault(r.name(), 0L),
                        Permission.keysOf(r)))
                .toList();
        List<RolesResponse.PermissionItem> permissions = Arrays.stream(Permission.values())
                .map(p -> new RolesResponse.PermissionItem(p.getKey(), p.getGroup(), p.isGuest()))
                .toList();
        return new RolesResponse(roles, permissions);
    }

    // ---------- Hỗ trợ ----------

    private User findUser(String userId) {
        return userRepository.findById(userId).orElseThrow(() -> AppException.notFound(USER_NOT_FOUND));
    }

    private AdminUserResponse toResponse(User user) {
        return userMapper.toAdminResponse(user, socialAccountRepository.findByUserId(user.getId()));
    }

    /** Ghi nhật ký lần bị từ chối (FAILURE + mã lỗi) rồi trả exception để ném. */
    private AppException rejected(AuditEvent.AuditEventBuilder audit, AppException error) {
        auditLogService.record(audit.failure(error.getMessageKey()).build());
        return error;
    }

    /** Map đủ mọi khóa theo thứ tự {@code keys}, khóa không có số liệu = 0. */
    private static Map<String, Long> withAllKeys(List<String> keys, Map<String, Long> counts) {
        Map<String, Long> result = new LinkedHashMap<>();
        keys.forEach(k -> result.put(k, counts.getOrDefault(k, 0L)));
        return result;
    }

    private static String statusName(UserStatus status) {
        return status != null ? status.name() : null;
    }

    private static String truncate(String value, int maxLength) {
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }
}
