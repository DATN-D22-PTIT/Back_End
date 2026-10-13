package com.weather.authen.repository;

import com.weather.authen.model.Role;
import com.weather.authen.model.User;
import com.weather.authen.model.UserRole;
import com.weather.authen.model.UserStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Cập nhật từng trường ($set) trên một document users, không ghi đè thay đổi đồng thời của các trường khác;
 * tìm kiếm / thống kê cho trang quản trị.
 */
public interface UserRepositoryCustom {

    /** $set lastLoginAt sau khi đăng nhập bằng mật khẩu thành công. */
    void updateLastLoginAt(String userId, Instant at);

    /**
     * $set fullName, phone, organization, updatedAt (thêm phoneVerified = false khi {@code resetPhoneVerified}) rồi trả
     * document sau cập nhật; rỗng nếu không có user. Trùng SĐT với user khác (unique index) ném DuplicateKeyException.
     */
    Optional<User> updateProfile(String userId, String fullName, String phone, String organization,
                                 boolean resetPhoneVerified, Instant now);

    /** $set phoneVerified = true, lastLoginAt, updatedAt sau khi xác thực OTP thành công. */
    void markPhoneVerifiedLogin(String userId, Instant now);

    /**
     * $set lastLoginAt, updatedAt sau khi đăng nhập SSO; thêm avatarUrl nếu khác null và emailVerified = true nếu
     * {@code emailVerified}.
     */
    void recordSocialLogin(String userId, Instant now, String avatarUrl, boolean emailVerified);

    /**
     * Tìm người dùng cho trang quản trị: {@code q} khớp một phần họ tên (không phân biệt hoa thường / dấu tiếng Việt),
     * email, SĐT (theo chữ số, bỏ số 0 đầu) hoặc đúng id; lọc theo vai trò / trạng thái nếu khác null.
     */
    Page<User> search(UserFilter filter, Pageable pageable);

    /** $set roles, updatedAt rồi trả document sau cập nhật; rỗng nếu không có user. */
    Optional<User> updateRoles(String userId, List<UserRole> roles, Instant now);

    /**
     * Khóa: $set status = LOCKED, lockReason, lockedAt, lockedBy. Mở khóa: $set status = ACTIVE, $unset lockReason,
     * lockedAt, lockedBy. Trả document sau cập nhật; rỗng nếu không có user.
     */
    Optional<User> updateStatus(String userId, UserStatus status, String reason, String changedBy, Instant now);

    /** Số người dùng ACTIVE có vai trò {@code role}. */
    long countActiveWithRole(Role role);

    /** true nếu user tồn tại, ACTIVE và có vai trò {@code role}. */
    boolean isActiveWithRole(String userId, Role role);

    /** Số người dùng theo từng vai trò (khóa = tên vai trò, vai trò không có ai thì không có khóa). */
    Map<String, Long> countByRole();

    /** Thống kê một lượt ($facet): tổng, theo vai trò, theo trạng thái, tạo mới / đăng nhập từ các mốc. */
    UserStats stats(Instant createdSince, Instant activeSince);

    /** Điều kiện lọc danh sách người dùng; trường null = không lọc. */
    record UserFilter(String q, Role role, UserStatus status) {
    }

    /**
     * Kết quả thống kê; {@code byRole} / {@code byStatus} chỉ có khóa của giá trị đang có người dùng.
     */
    record UserStats(long total, Map<String, Long> byRole, Map<String, Long> byStatus,
                     long createdSince, long activeSince) {
    }
}
