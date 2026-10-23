package com.weather.authen.service.impl;

import com.weather.authen.config.SecurityConfig;
import com.weather.authen.constant.AuditKeys;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.dto.response.ProviderResponse;
import com.weather.authen.mapper.SocialAccountMapper;
import com.weather.authen.mapper.UserMapper;
import com.weather.authen.model.AuditAction;
import com.weather.authen.model.AuditEvent;
import com.weather.authen.model.AuthProvider;
import com.weather.authen.model.LoginMethod;
import com.weather.authen.model.SocialAccount;
import com.weather.authen.model.SocialProfile;
import com.weather.authen.model.User;
import com.weather.authen.model.UserStatus;
import com.weather.authen.repository.SocialAccountRepository;
import com.weather.authen.repository.UserRepository;
import com.weather.authen.service.AuditLogService;
import com.weather.authen.service.SocialLoginService;
import com.weather.authen.service.TokenService;
import com.weather.commons.exception.AppException;
import com.weather.commons.i18n.Messages;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static com.weather.authen.util.AuditUtils.details;

/**
 * Xử lý đăng nhập SSO qua Google (Gmail) và Microsoft (Outlook / Hotmail / Office 365).
 * Ghi nhật ký LOGIN (thành công / thất bại) và REGISTER khi tạo tài khoản mới từ hồ sơ SSO.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SocialLoginServiceImpl implements SocialLoginService {

    private static final int MAX_NAME_LENGTH = 150;
    private static final String LOGIN_FAILED = "auth.social.loginFailed";

    private final UserRepository userRepository;
    private final SocialAccountRepository socialAccountRepository;
    private final TokenService tokenService;
    private final UserMapper userMapper;
    private final SocialAccountMapper socialAccountMapper;
    private final Messages messages;
    private final ObjectProvider<ClientRegistrationRepository> clientRegistrations;
    private final AuditLogService auditLogService;

    @Override
    public AuthResponse login(SocialProfile profile) {
        String method = LoginMethod.of(profile.provider()).name();
        try {
            AuthResponse auth = doLogin(profile);
            auditLogService.record(AuditEvent.builder()
                    .userId(auth.user().id())
                    .userName(auth.user().fullName())
                    .action(AuditAction.LOGIN)
                    .success()
                    .after(details(AuditKeys.METHOD, method))
                    .build());
            return auth;
        } catch (RuntimeException e) {
            String code = e instanceof AppException app ? app.getMessageKey() : LOGIN_FAILED;
            User known = knownUser(profile).orElse(null);
            auditLogService.record(AuditEvent.builder()
                    .actor(known)
                    .userName(known != null ? known.getFullName() : profile.email())
                    .action(AuditAction.LOGIN)
                    .failure(code)
                    .after(details(AuditKeys.METHOD, method, AuditKeys.IDENTIFIER, profile.email()))
                    .build());
            throw e;
        }
    }

    /** Tài khoản đã liên kết với định danh SSO này, hoặc có cùng email (để ghi nhật ký lần thất bại). */
    private Optional<User> knownUser(SocialProfile profile) {
        try {
            Optional<User> linked = StringUtils.hasText(profile.providerUserId())
                    ? socialAccountRepository.findByProviderAndProviderUserId(profile.provider(), profile.providerUserId())
                    .flatMap(a -> userRepository.findById(a.getUserId()))
                    : Optional.empty();
            if (linked.isPresent() || !StringUtils.hasText(profile.email())) {
                return linked;
            }
            return userRepository.findByEmail(profile.email().trim().toLowerCase());
        } catch (RuntimeException e) {
            log.warn("Không tra được tài khoản cho nhật ký đăng nhập {}: {}", profile.provider(), e.toString());
            return Optional.empty();
        }
    }

    private AuthResponse doLogin(SocialProfile profile) {
        if (!StringUtils.hasText(profile.providerUserId())) {
            throw AppException.badRequest("auth.social.noIdentity", profile.provider().name());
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
                        .orElseThrow(() -> AppException.unauthorized("auth.social.loginFailed"));
            }
        } else if (user == null) {
            // Liên kết trỏ tới user đã bị xóa: tạo/tìm lại user rồi trỏ liên kết sang đó.
            user = resolveOrCreateUser(profile, email);
            account.setUserId(user.getId());
        }

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.unauthorized("auth.account.locked");
        }

        // Chỉ ghi avatarUrl khi user chưa có ảnh; chỉ đánh dấu emailVerified khi nhà cung cấp xác nhận đúng email này.
        String newAvatarUrl = null;
        if (!StringUtils.hasText(user.getAvatarUrl()) && StringUtils.hasText(profile.avatarUrl())) {
            user.setAvatarUrl(profile.avatarUrl());
            newAvatarUrl = profile.avatarUrl();
        }
        boolean markEmailVerified = false;
        if (profile.emailVerified() && email != null && email.equals(user.getEmail())) {
            user.setEmailVerified(true);
            markEmailVerified = true;
        }
        user.setLastLoginAt(now);
        userRepository.recordSocialLogin(user.getId(), now, newAvatarUrl, markEmailVerified);

        socialAccountRepository.recordLogin(account.getId(), account.getUserId(), now);

        return tokenService.issueTokens(user);
    }

    /** Tạo liên kết mới; nếu unique index (provider, providerUserId) báo trùng thì trả liên kết đã có. */
    private SocialAccount linkAccount(SocialProfile profile, String email, User user, Instant now) {
        try {
            return socialAccountRepository.insert(socialAccountMapper.toNewAccount(profile, user.getId(), email, now));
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

        String fullName = truncate(StringUtils.hasText(profile.fullName()) ? profile.fullName().trim() : defaultName(email));
        User user = userMapper.toNewSocialUser(profile, email, fullName, Instant.now());
        try {
            User created = userRepository.insert(user);
            auditLogService.record(AuditEvent.builder()
                    .actor(created)
                    .action(AuditAction.REGISTER)
                    .targetUser(created)
                    .success()
                    .after(details(AuditKeys.METHOD, LoginMethod.of(profile.provider()).name()))
                    .build());
            return created;
        } catch (DuplicateKeyException e) {
            // Email vừa được đăng ký bởi request khác: áp dụng cùng quy tắc liên kết.
            User other = userRepository.findByEmail(email).orElseThrow(() -> e);
            return linkExisting(profile, email, other);
        }
    }

    private User linkExisting(SocialProfile profile, String email, User existing) {
        if (!profile.emailVerified()) {
            throw AppException.conflict("auth.social.emailExists", email);
        }
        log.info("Liên kết tài khoản {} vào userId={}", profile.provider(), existing.getId());
        return existing;
    }

    /** users.fullName tối đa 150 ký tự (validator của collection). */
    private static String truncate(String name) {
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }

    private String defaultName(String email) {
        return email != null ? email.substring(0, email.indexOf('@')) : messages.get("auth.user.defaultName");
    }

    @Override
    public List<ProviderResponse> providers() {
        ClientRegistrationRepository repo = clientRegistrations.getIfAvailable();
        return Arrays.stream(AuthProvider.values())
                .map(p -> {
                    ClientRegistration reg = repo == null ? null : repo.findByRegistrationId(p.getRegistrationId());
                    return new ProviderResponse(
                            p.getRegistrationId(),
                            reg != null ? reg.getClientName() : p.name(),
                            SecurityConfig.OAUTH2_AUTHORIZATION_BASE + "/" + p.getRegistrationId(),
                            isConfigured(reg));
                })
                .toList();
    }

    /** Client-id còn để giá trị mẫu (your-...) hoặc trống thì coi như chưa cấu hình. */
    private static boolean isConfigured(ClientRegistration reg) {
        if (reg == null) {
            return false;
        }
        String id = reg.getClientId();
        return id != null && !id.isBlank() && !id.startsWith("your-");
    }
}
