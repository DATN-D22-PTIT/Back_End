package com.weather.authen.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Người dùng hệ thống (collection weather_auth_db.users).
 * <p>
 * email và phone đều có thể null (đăng ký bằng SĐT thì chưa có email và ngược lại).
 * Tính duy nhất được đảm bảo bằng partial unique index ux_users_email / ux_users_phone
 * (xem {@link com.weather.authen.config.MongoIndexInitializer}); service vẫn kiểm tra trước để trả lỗi thân thiện.
 * Vai trò được nhúng trực tiếp trong document.
 */
@Document(collection = "users")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class User {

    @Id
    private String id;

    private String fullName;

    /** Luôn lưu chữ thường. */
    private String email;

    /** Định dạng E.164 (+84...). */
    private String phone;

    private String organization;

    private String avatarUrl;

    private boolean emailVerified;

    private boolean phoneVerified;

    @Builder.Default
    private UserStatus status = UserStatus.ACTIVE;

    @Builder.Default
    private List<UserRole> roles = new ArrayList<>();

    /** Lý do khóa do quản trị viên nhập (chỉ có khi status = LOCKED). */
    private String lockReason;

    /** Thời điểm bị khóa (chỉ có khi status = LOCKED). */
    private Instant lockedAt;

    /** userId của quản trị viên đã khóa (chỉ có khi status = LOCKED). */
    private String lockedBy;

    private Instant lastLoginAt;

    private Instant createdAt;

    private Instant updatedAt;

    public void addRole(Role role) {
        if (roles == null) {
            roles = new ArrayList<>();
        }
        boolean exists = roles.stream().anyMatch(r -> r.getRole() == role);
        if (!exists) {
            roles.add(UserRole.builder().role(role).assignedAt(Instant.now()).build());
        }
    }

    public List<String> roleNames() {
        if (roles == null) {
            return List.of();
        }
        return roles.stream().map(r -> r.getRole().name()).distinct().sorted().toList();
    }

    public boolean hasRole(Role role) {
        return roles != null && roles.stream().anyMatch(r -> r.getRole() == role);
    }
}
