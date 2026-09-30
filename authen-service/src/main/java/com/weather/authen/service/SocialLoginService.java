package com.weather.authen.service;

import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.entity.AuthProvider;
import com.weather.authen.entity.Role;
import com.weather.authen.entity.SocialAccount;
import com.weather.authen.entity.User;
import com.weather.authen.entity.UserStatus;
import com.weather.authen.repository.SocialAccountRepository;
import com.weather.authen.repository.UserRepository;
import com.weather.commons.exception.AppException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * Xử lý đăng nhập SSO qua Google (Gmail) và Microsoft (Outlook / Hotmail / Office 365).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SocialLoginService {

    private static final int MAX_NAME_LENGTH = 150;

    private final UserRepository userRepository;
    private final SocialAccountRepository socialAccountRepository;
    private final MongoTemplate mongoTemplate;
    private final TokenService tokenService;

    /**
     * Thông tin định danh chuẩn hóa từ nhà cung cấp.
     *
     * @param emailVerified chỉ khi true mới được phép tự liên kết vào tài khoản đã có cùng email,
     *                      tránh chiếm đoạt tài khoản bằng email chưa xác thực.
     */
    public record SocialProfile(AuthProvider provider, String providerUserId, String email,
                                boolean emailVerified, String fullName, String avatarUrl) {
    }

    public AuthResponse login(SocialProfile profile) {
        if (!StringUtils.hasText(profile.providerUserId())) {
            throw AppException.badRequest("Không lấy được định danh từ " + profile.provider());
        }
        String email = StringUtils.hasText(profile.email()) ? profile.email().trim().toLowerCase() : null;
        Instant now = Instant.now();

        SocialAccount account = socialAccountRepository
                .findByProviderAndProviderUserId(profile.provider(), profile.providerUserId())
                .orElse(null);

        User user = account != null ? userRepository.findById(account.getUserId()).orElse(null) : null;
        if (account == null) {
            user = resolveOrCreateUser(profile, email);
            account = linkAccount(profile, email, user, now);
            if (!account.getUserId().equals(user.getId())) {
                // Request đồng thời đã liên kết trước, dùng tài khoản đã liên kết.
                user = userRepository.findById(account.getUserId())
                        .orElseThrow(() -> AppException.unauthorized("Đăng nhập thất bại, vui lòng thử lại"));
            }
        } else if (user == null) {
            // Liên kết trỏ tới user đã bị xóa: tạo/tìm lại user rồi trỏ liên kết sang đó.
            user = resolveOrCreateUser(profile, email);
            account.setUserId(user.getId());
        }

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.forbidden("Tài khoản đã bị khóa");
        }

        Update userUpdate = new Update().set("lastLoginAt", now).set("updatedAt", now);
        if (!StringUtils.hasText(user.getAvatarUrl()) && StringUtils.hasText(profile.avatarUrl())) {
            user.setAvatarUrl(profile.avatarUrl());
            userUpdate.set("avatarUrl", profile.avatarUrl());
        }
        if (profile.emailVerified() && email != null && email.equals(user.getEmail())) {
            user.setEmailVerified(true);
            userUpdate.set("emailVerified", true);
        }
        user.setLastLoginAt(now);
        mongoTemplate.updateFirst(query(where("_id").is(user.getId())), userUpdate, User.class);

        mongoTemplate.updateFirst(query(where("_id").is(account.getId())),
                new Update().set("lastLoginAt", now).set("userId", account.getUserId()), SocialAccount.class);

        return tokenService.issueTokens(user);
    }

    /** Tạo liên kết mới; nếu unique index (provider, providerUserId) báo trùng thì trả liên kết đã có. */
    private SocialAccount linkAccount(SocialProfile profile, String email, User user, Instant now) {
        try {
            return socialAccountRepository.insert(SocialAccount.builder()
                    .userId(user.getId())
                    .provider(profile.provider())
                    .providerUserId(profile.providerUserId())
                    .email(email)
                    .createdAt(now)
                    .lastLoginAt(now)
                    .build());
        } catch (DuplicateKeyException e) {
            return socialAccountRepository
                    .findByProviderAndProviderUserId(profile.provider(), profile.providerUserId())
                    .orElseThrow(() -> e);
        }
    }

    private User resolveOrCreateUser(SocialProfile profile, String email) {
        if (email != null) {
            var existing = userRepository.findByEmail(email);
            if (existing.isPresent()) {
                return linkExisting(profile, email, existing.get());
            }
        }

        Instant now = Instant.now();
        User user = User.builder()
                .fullName(truncate(StringUtils.hasText(profile.fullName()) ? profile.fullName().trim() : defaultName(email)))
                .email(email)
                .avatarUrl(profile.avatarUrl())
                .emailVerified(profile.emailVerified())
                .phoneVerified(false)
                .status(UserStatus.ACTIVE)
                .createdAt(now)
                .updatedAt(now)
                .build();
        user.addRole(Role.USER);
        try {
            return userRepository.insert(user);
        } catch (DuplicateKeyException e) {
            // Email vừa được đăng ký bởi request khác: áp dụng cùng quy tắc liên kết.
            User other = userRepository.findByEmail(email).orElseThrow(() -> e);
            return linkExisting(profile, email, other);
        }
    }

    private User linkExisting(SocialProfile profile, String email, User existing) {
        if (!profile.emailVerified()) {
            throw AppException.conflict("Email " + email + " đã được đăng ký. "
                    + "Vui lòng đăng nhập bằng phương thức cũ rồi liên kết tài khoản.");
        }
        log.info("Liên kết tài khoản {} vào userId={}", profile.provider(), existing.getId());
        return existing;
    }

    /** users.fullName tối đa 150 ký tự (validator của collection). */
    private static String truncate(String name) {
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }

    private String defaultName(String email) {
        return email != null ? email.substring(0, email.indexOf('@')) : "Người dùng";
    }
}
