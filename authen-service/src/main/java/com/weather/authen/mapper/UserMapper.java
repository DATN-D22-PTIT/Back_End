package com.weather.authen.mapper;

import com.weather.authen.dto.request.CreateUserRequest;
import com.weather.authen.dto.request.RegisterRequest;
import com.weather.authen.dto.response.AdminUserResponse;
import com.weather.authen.dto.response.UserResponse;
import com.weather.authen.model.Role;
import com.weather.authen.model.SocialAccount;
import com.weather.authen.model.SocialProfile;
import com.weather.authen.model.User;
import com.weather.authen.model.UserRole;
import com.weather.authen.model.UserStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Chuyển đổi User (users) <-> dto. Chỉ chuyển đổi dữ liệu, không truy cập DB: service đọc sẵn các liên kết SSO,
 * trạng thái mật khẩu, chuẩn hóa email / SĐT và chọn tên hiển thị rồi truyền vào.
 */
@Component
public class UserMapper {

    /**
     * User -> UserResponse.
     *
     * @param linkedAccounts các liên kết SSO của user (social_accounts); mỗi nhà cung cấp chỉ liệt kê một lần
     * @param hasPassword    user đã có bản ghi user_credentials (đăng nhập được bằng mật khẩu)
     */
    public UserResponse toResponse(User user, List<SocialAccount> linkedAccounts, boolean hasPassword) {
        List<String> providers = providerNames(linkedAccounts);
        return new UserResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                user.getOrganization(),
                user.getAvatarUrl(),
                user.isEmailVerified(),
                user.isPhoneVerified(),
                user.roleNames(),
                providers,
                hasPassword,
                user.getCreatedAt());
    }

    /**
     * User -> AdminUserResponse (trang quản trị).
     *
     * @param linkedAccounts các liên kết SSO của user; mỗi nhà cung cấp chỉ liệt kê một lần
     */
    public AdminUserResponse toAdminResponse(User user, List<SocialAccount> linkedAccounts) {
        boolean locked = user.getStatus() == UserStatus.LOCKED;
        return new AdminUserResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                user.getOrganization(),
                user.getAvatarUrl(),
                user.roleNames(),
                user.getStatus() != null ? user.getStatus().name() : null,
                user.isEmailVerified(),
                user.isPhoneVerified(),
                providerNames(linkedAccounts),
                user.getLastLoginAt(),
                user.getCreatedAt(),
                locked ? user.getLockReason() : null,
                locked ? user.getLockedAt() : null);
    }

    /**
     * CreateUserRequest -> User mới do quản trị viên tạo (ACTIVE, chưa xác thực email / SĐT, chưa đăng nhập lần nào).
     *
     * @param email   email đã chuẩn hóa hoặc null
     * @param phone   SĐT đã chuẩn hóa E.164 hoặc null
     * @param roles   vai trò đã bỏ trùng
     * @param adminId userId của quản trị viên tạo (assignedBy của các vai trò)
     */
    public User toNewAdminUser(CreateUserRequest req, String email, String phone, Collection<Role> roles,
                               String adminId, Instant now) {
        return User.builder()
                .fullName(req.fullName().trim())
                .email(email)
                .phone(phone)
                .organization(StringUtils.hasText(req.organization()) ? req.organization().trim() : null)
                .emailVerified(false)
                .phoneVerified(false)
                .status(UserStatus.ACTIVE)
                .roles(new ArrayList<>(roles.stream()
                        .map(r -> UserRole.builder().role(r).assignedAt(now).assignedBy(adminId).build())
                        .toList()))
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private static List<String> providerNames(List<SocialAccount> linkedAccounts) {
        return linkedAccounts.stream()
                .map(sa -> sa.getProvider().name())
                .distinct()
                .toList();
    }

    /**
     * RegisterRequest -> User mới (vai trò USER, ACTIVE, chưa xác thực email / SĐT).
     *
     * @param email email đã chuẩn hóa (trim, chữ thường)
     * @param phone SĐT đã chuẩn hóa E.164, null nếu không nhập
     */
    public User toNewUser(RegisterRequest req, String email, String phone, Instant now) {
        User user = User.builder()
                .fullName(req.fullName().trim())
                .email(email)
                .phone(phone)
                .organization(StringUtils.hasText(req.organization()) ? req.organization().trim() : null)
                .emailVerified(false)
                .phoneVerified(false)
                .status(UserStatus.ACTIVE)
                .lastLoginAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();
        user.addRole(Role.USER);
        return user;
    }

    /**
     * User mới tự đăng ký khi xác thực OTP lần đầu (vai trò USER, ACTIVE, SĐT đã xác thực).
     *
     * @param phone    SĐT đã chuẩn hóa E.164
     * @param fullName tên người dùng nhập hoặc tên mặc định do service chọn
     */
    public User toNewPhoneUser(String phone, String fullName, Instant now) {
        User user = User.builder()
                .fullName(fullName)
                .phone(phone)
                .phoneVerified(true)
                .emailVerified(false)
                .status(UserStatus.ACTIVE)
                .createdAt(now)
                .updatedAt(now)
                .build();
        user.addRole(Role.USER);
        return user;
    }

    /**
     * Hồ sơ SSO -> User mới (vai trò USER, ACTIVE); emailVerified theo xác nhận của nhà cung cấp.
     *
     * @param email    email đã chuẩn hóa (chữ thường) hoặc null
     * @param fullName tên đã chọn và cắt theo giới hạn của collection
     */
    public User toNewSocialUser(SocialProfile profile, String email, String fullName, Instant now) {
        User user = User.builder()
                .fullName(fullName)
                .email(email)
                .avatarUrl(profile.avatarUrl())
                .emailVerified(profile.emailVerified())
                .phoneVerified(false)
                .status(UserStatus.ACTIVE)
                .createdAt(now)
                .updatedAt(now)
                .build();
        user.addRole(Role.USER);
        return user;
    }
}
