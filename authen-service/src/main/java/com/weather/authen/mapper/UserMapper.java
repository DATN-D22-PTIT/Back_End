package com.weather.authen.mapper;

import com.weather.authen.dto.request.RegisterRequest;
import com.weather.authen.dto.response.UserResponse;
import com.weather.authen.model.Role;
import com.weather.authen.model.SocialAccount;
import com.weather.authen.model.SocialProfile;
import com.weather.authen.model.User;
import com.weather.authen.model.UserStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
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
        List<String> providers = linkedAccounts.stream()
                .map(sa -> sa.getProvider().name())
                .distinct()
                .toList();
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
