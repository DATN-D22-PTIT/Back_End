package com.weather.authen.service.impl;

import com.weather.authen.config.AppProperties;
import com.weather.authen.constant.AuditKeys;
import com.weather.authen.dto.request.ChangePasswordRequest;
import com.weather.authen.dto.request.LoginRequest;
import com.weather.authen.dto.request.RegisterRequest;
import com.weather.authen.dto.request.UpdateProfileRequest;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.dto.response.UserResponse;
import com.weather.authen.mapper.UserMapper;
import com.weather.authen.model.AuditAction;
import com.weather.authen.model.AuditEvent;
import com.weather.authen.model.LoginMethod;
import com.weather.authen.model.User;
import com.weather.authen.model.UserCredential;
import com.weather.authen.model.UserStatus;
import com.weather.authen.repository.UserCredentialRepository;
import com.weather.authen.repository.UserRepository;
import com.weather.authen.service.AuditLogService;
import com.weather.authen.service.AuthService;
import com.weather.authen.service.TokenService;
import com.weather.authen.service.UserProfileService;
import com.weather.authen.util.MongoErrorUtils;
import com.weather.authen.util.PhoneUtils;
import com.weather.commons.exception.AppException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static com.weather.authen.util.AuditUtils.details;

/**
 * Đăng ký, đăng nhập bằng email/số điện thoại + mật khẩu, cập nhật hồ sơ và đổi mật khẩu.
 * <p>
 * Không có transaction nhiều document: tính duy nhất email/SĐT dựa vào unique index,
 * các cập nhật hồ sơ dùng $set trên một document để không ghi đè thay đổi đồng thời.
 * Ghi nhật ký REGISTER, LOGIN (thành công / thất bại), PROFILE_UPDATE, PASSWORD_CHANGE.
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private static final String INVALID_CREDENTIALS = "auth.credentials.invalid";
    private static final String PASSWORD_CHANGED_CONCURRENTLY = "auth.password.changedConcurrently";
    private static final String CURRENT_PASSWORD_INVALID = "auth.password.currentInvalid";
    /** users.fullName tối đa 150 ký tự: tên người thực hiện trong nhật ký khi chỉ có email / SĐT đã nhập. */
    private static final int MAX_IDENTIFIER_LENGTH = 150;

    private final UserRepository userRepository;
    private final UserCredentialRepository credentialRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final UserProfileService userProfileService;
    private final UserMapper userMapper;
    private final AuditLogService auditLogService;
    private final AppProperties appProperties;

    @Override
    public AuthResponse register(RegisterRequest req) {
        if (!req.password().equals(req.confirmPassword())) {
            throw AppException.badRequest("auth.password.mismatch");
        }

        String email = req.email().trim().toLowerCase();
        String phone = PhoneUtils.normalize(req.phone());

        if (userRepository.existsByEmail(email)) {
            throw AppException.conflict(MongoErrorUtils.EMAIL_IN_USE);
        }
        if (phone != null && userRepository.existsByPhone(phone)) {
            throw AppException.conflict(MongoErrorUtils.PHONE_IN_USE);
        }

        String passwordHash = passwordEncoder.encode(req.password());
        Instant now = Instant.now();
        User user = userMapper.toNewUser(req, email, phone, now);
        try {
            // Hai request đăng ký đồng thời cùng email: unique index chặn request thứ hai.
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

        AuthResponse auth = tokenService.issueTokens(user);
        auditLogService.record(AuditEvent.builder()
                .actor(user)
                .action(AuditAction.REGISTER)
                .targetUser(user)
                .success()
                .after(details(AuditKeys.METHOD, LoginMethod.PASSWORD.name()))
                .build());
        return auth;
    }

    @Override
    public AuthResponse login(LoginRequest req) {
        User user = findByIdentifier(req.identifier()).orElse(null);
        try {
            AuthResponse auth = authenticate(user, req.password());
            auditLogService.record(AuditEvent.builder()
                    .actor(user)
                    .action(AuditAction.LOGIN)
                    .success()
                    .after(details(AuditKeys.METHOD, LoginMethod.PASSWORD.name()))
                    .build());
            return auth;
        } catch (AppException e) {
            // Không xác định được tài khoản: ghi email / SĐT đã nhập thay cho họ tên để tra soát.
            String identifier = truncate(req.identifier().trim(), MAX_IDENTIFIER_LENGTH);
            auditLogService.record(AuditEvent.builder()
                    .actor(user)
                    .userName(user != null ? user.getFullName() : identifier)
                    .action(AuditAction.LOGIN)
                    .failure(e.getMessageKey())
                    .after(user != null
                            ? details(AuditKeys.METHOD, LoginMethod.PASSWORD.name())
                            : details(AuditKeys.METHOD, LoginMethod.PASSWORD.name(), AuditKeys.IDENTIFIER, identifier))
                    .build());
            throw e;
        }
    }

    /** Kiểm tra mật khẩu và trạng thái (sai tài khoản / mật khẩu → 401, bị khóa → 401 auth.account.locked) rồi cấp token. */
    private AuthResponse authenticate(User user, String password) {
        if (user == null) {
            throw AppException.unauthorized(INVALID_CREDENTIALS);
        }
        UserCredential credential = credentialRepository.findById(user.getId())
                .orElseThrow(() -> AppException.unauthorized(INVALID_CREDENTIALS));

        // Chống dò mật khẩu: đang bị khóa tạm thì không kiểm tra mật khẩu (429, như giới hạn OTP).
        AppProperties.Login limits = appProperties.getLogin();
        Instant checkedAt = Instant.now();
        if (credential.getLockedUntil() != null && credential.getLockedUntil().isAfter(checkedAt)) {
            throw lockedOut(credential.getLockedUntil(), checkedAt);
        }
        if (!passwordEncoder.matches(password, credential.getPasswordHash())) {
            Instant lockUntil = checkedAt.plusSeconds(limits.getLockSeconds());
            if (credentialRepository.recordFailedLogin(user.getId(), limits.getMaxFailedAttempts(), lockUntil)) {
                throw lockedOut(lockUntil, checkedAt);
            }
            throw AppException.unauthorized(INVALID_CREDENTIALS);
        }
        credentialRepository.clearFailedLogins(user.getId());
        // Chỉ báo "bị khóa" khi đã đúng mật khẩu: không để lộ trạng thái tài khoản cho người không biết mật khẩu.
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.unauthorized("auth.account.locked");
        }
        Instant now = Instant.now();
        userRepository.updateLastLoginAt(user.getId(), now);
        user.setLastLoginAt(now);
        return tokenService.issueTokens(user);
    }

    private static AppException lockedOut(Instant lockedUntil, Instant now) {
        long minutes = Math.max(1, (Duration.between(now, lockedUntil).getSeconds() + 59) / 60);
        return AppException.tooManyRequests("auth.login.tooManyAttempts", minutes);
    }

    @Override
    public UserResponse getProfile(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> AppException.notFound("auth.user.notFound"));
        return userProfileService.buildResponse(user);
    }

    @Override
    public UserResponse updateProfile(String userId, UpdateProfileRequest req) {
        User user = getActiveUser(userId);
        String phone = PhoneUtils.normalize(req.phone());

        String fullName = req.fullName().trim();
        String organization = StringUtils.hasText(req.organization()) ? req.organization().trim() : null;
        Instant now = Instant.now();
        boolean resetPhoneVerified = false;

        if (phone != null && !phone.equals(user.getPhone())) {
            userRepository.findByPhone(phone)
                    .filter(other -> !other.getId().equals(userId))
                    .ifPresent(other -> {
                        throw AppException.conflict(MongoErrorUtils.PHONE_IN_USE);
                    });
            // SĐT mới cần xác thực lại qua OTP.
            resetPhoneVerified = true;
        }

        Optional<User> saved;
        try {
            saved = userRepository.updateProfile(userId, fullName, phone, organization, resetPhoneVerified, now);
        } catch (DuplicateKeyException e) {
            throw MongoErrorUtils.userConflict(e);
        }
        User updated = saved.orElseThrow(() -> AppException.notFound("auth.user.notFound"));
        auditLogService.record(AuditEvent.builder()
                .actor(updated)
                .action(AuditAction.PROFILE_UPDATE)
                .targetUser(updated)
                .success()
                .before(details(AuditKeys.FULL_NAME, user.getFullName(), AuditKeys.PHONE, user.getPhone(),
                        AuditKeys.ORGANIZATION, user.getOrganization()))
                .after(details(AuditKeys.FULL_NAME, updated.getFullName(), AuditKeys.PHONE, updated.getPhone(),
                        AuditKeys.ORGANIZATION, updated.getOrganization()))
                .build());
        return userProfileService.buildResponse(updated);
    }

    @Override
    public AuthResponse changePassword(String userId, ChangePasswordRequest req) {
        if (!req.newPassword().equals(req.confirmPassword())) {
            throw AppException.badRequest("auth.password.mismatch");
        }
        User user = getActiveUser(userId);
        UserCredential credential = credentialRepository.findById(userId).orElse(null);

        if (credential != null) {
            if (!StringUtils.hasText(req.currentPassword())
                    || !passwordEncoder.matches(req.currentPassword(), credential.getPasswordHash())) {
                auditLogService.record(AuditEvent.builder()
                        .actor(user)
                        .action(AuditAction.PASSWORD_CHANGE)
                        .targetUser(user)
                        .failure(CURRENT_PASSWORD_INVALID)
                        .build());
                throw AppException.badRequest(CURRENT_PASSWORD_INVALID);
            }
            if (passwordEncoder.matches(req.newPassword(), credential.getPasswordHash())) {
                throw AppException.badRequest("auth.password.sameAsCurrent");
            }
            // Compare-and-set: chỉ ghi nếu hash chưa bị request khác đổi trong lúc kiểm tra.
            boolean updated = credentialRepository.updatePasswordHashIfMatches(userId, credential.getPasswordHash(),
                    passwordEncoder.encode(req.newPassword()), Instant.now());
            if (!updated) {
                throw AppException.conflict(PASSWORD_CHANGED_CONCURRENTLY);
            }
        } else {
            try {
                credentialRepository.insert(UserCredential.builder()
                        .userId(userId)
                        .passwordHash(passwordEncoder.encode(req.newPassword()))
                        .updatedAt(Instant.now())
                        .build());
            } catch (DuplicateKeyException e) {
                throw AppException.conflict(PASSWORD_CHANGED_CONCURRENTLY);
            }
        }

        tokenService.revokeAll(userId);
        AuthResponse auth = tokenService.issueTokens(user);
        auditLogService.record(AuditEvent.builder()
                .actor(user)
                .action(AuditAction.PASSWORD_CHANGE)
                .targetUser(user)
                .success()
                .after(details(AuditKeys.FIRST_PASSWORD, credential == null))
                .build());
        return auth;
    }

    private User getActiveUser(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> AppException.notFound("auth.user.notFound"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.unauthorized("auth.account.locked");
        }
        return user;
    }

    private static String truncate(String value, int maxLength) {
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }

    private Optional<User> findByIdentifier(String identifier) {
        String value = identifier.trim();
        if (value.contains("@")) {
            return userRepository.findByEmail(value.toLowerCase());
        }
        if (PhoneUtils.looksLikePhone(value)) {
            return userRepository.findByPhone(PhoneUtils.normalize(value));
        }
        return Optional.empty();
    }
}
