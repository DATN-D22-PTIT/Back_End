package com.weather.authen.service.impl;

import com.weather.authen.dto.request.ChangePasswordRequest;
import com.weather.authen.dto.request.LoginRequest;
import com.weather.authen.dto.request.RegisterRequest;
import com.weather.authen.dto.request.UpdateProfileRequest;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.dto.response.UserResponse;
import com.weather.authen.mapper.UserMapper;
import com.weather.authen.model.User;
import com.weather.authen.model.UserCredential;
import com.weather.authen.model.UserStatus;
import com.weather.authen.repository.UserCredentialRepository;
import com.weather.authen.repository.UserRepository;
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

import java.time.Instant;
import java.util.Optional;

/**
 * Đăng ký, đăng nhập bằng email/số điện thoại + mật khẩu, cập nhật hồ sơ và đổi mật khẩu.
 * <p>
 * Không có transaction nhiều document: tính duy nhất email/SĐT dựa vào unique index,
 * các cập nhật hồ sơ dùng $set trên một document để không ghi đè thay đổi đồng thời.
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private static final String INVALID_CREDENTIALS = "auth.credentials.invalid";
    private static final String PASSWORD_CHANGED_CONCURRENTLY = "auth.password.changedConcurrently";

    private final UserRepository userRepository;
    private final UserCredentialRepository credentialRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final UserProfileService userProfileService;
    private final UserMapper userMapper;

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

        return tokenService.issueTokens(user);
    }

    @Override
    public AuthResponse login(LoginRequest req) {
        User user = findByIdentifier(req.identifier())
                .orElseThrow(() -> AppException.unauthorized(INVALID_CREDENTIALS));

        UserCredential credential = credentialRepository.findById(user.getId())
                .orElseThrow(() -> AppException.unauthorized(INVALID_CREDENTIALS));

        if (!passwordEncoder.matches(req.password(), credential.getPasswordHash())) {
            throw AppException.unauthorized(INVALID_CREDENTIALS);
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.forbidden("auth.account.locked");
        }
        Instant now = Instant.now();
        userRepository.updateLastLoginAt(user.getId(), now);
        user.setLastLoginAt(now);
        return tokenService.issueTokens(user);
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
        return userProfileService.buildResponse(saved.orElseThrow(() -> AppException.notFound("auth.user.notFound")));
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
                throw AppException.badRequest("auth.password.currentInvalid");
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
        return tokenService.issueTokens(user);
    }

    private User getActiveUser(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> AppException.notFound("auth.user.notFound"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.forbidden("auth.account.locked");
        }
        return user;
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
