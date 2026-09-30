package com.weather.authen.service;

import com.weather.authen.dto.request.ChangePasswordRequest;
import com.weather.authen.dto.request.LoginRequest;
import com.weather.authen.dto.request.RegisterRequest;
import com.weather.authen.dto.request.UpdateProfileRequest;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.dto.response.UserResponse;
import com.weather.authen.entity.Role;
import com.weather.authen.entity.User;
import com.weather.authen.entity.UserCredential;
import com.weather.authen.entity.UserStatus;
import com.weather.authen.repository.UserCredentialRepository;
import com.weather.authen.repository.UserRepository;
import com.weather.authen.util.MongoErrors;
import com.weather.authen.util.PhoneUtils;
import com.weather.commons.exception.AppException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * Đăng ký, đăng nhập bằng email/số điện thoại + mật khẩu, cập nhật hồ sơ và đổi mật khẩu.
 * <p>
 * Không có transaction nhiều document: tính duy nhất email/SĐT dựa vào unique index,
 * các cập nhật hồ sơ dùng $set trên một document để không ghi đè thay đổi đồng thời.
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String INVALID_CREDENTIALS = "Tài khoản hoặc mật khẩu không đúng";
    private static final String PASSWORD_CHANGED_CONCURRENTLY = "Mật khẩu vừa được thay đổi, vui lòng thử lại";

    private final UserRepository userRepository;
    private final UserCredentialRepository credentialRepository;
    private final MongoTemplate mongoTemplate;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final UserMapper userMapper;

    public AuthResponse register(RegisterRequest req) {
        if (!req.password().equals(req.confirmPassword())) {
            throw AppException.badRequest("Mật khẩu nhập lại không khớp");
        }

        String email = req.email().trim().toLowerCase();
        String phone = PhoneUtils.normalize(req.phone());

        if (userRepository.existsByEmail(email)) {
            throw AppException.conflict(MongoErrors.EMAIL_IN_USE);
        }
        if (phone != null && userRepository.existsByPhone(phone)) {
            throw AppException.conflict(MongoErrors.PHONE_IN_USE);
        }

        String passwordHash = passwordEncoder.encode(req.password());
        Instant now = Instant.now();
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
        try {
            // Hai request đăng ký đồng thời cùng email: unique index chặn request thứ hai.
            user = userRepository.insert(user);
        } catch (DuplicateKeyException e) {
            throw MongoErrors.userConflict(e);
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

    public AuthResponse login(LoginRequest req) {
        User user = findByIdentifier(req.identifier())
                .orElseThrow(() -> AppException.unauthorized(INVALID_CREDENTIALS));

        UserCredential credential = credentialRepository.findById(user.getId())
                .orElseThrow(() -> AppException.unauthorized(INVALID_CREDENTIALS));

        if (!passwordEncoder.matches(req.password(), credential.getPasswordHash())) {
            throw AppException.unauthorized(INVALID_CREDENTIALS);
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.forbidden("Tài khoản đã bị khóa");
        }
        Instant now = Instant.now();
        mongoTemplate.updateFirst(query(where("_id").is(user.getId())),
                new Update().set("lastLoginAt", now), User.class);
        user.setLastLoginAt(now);
        return tokenService.issueTokens(user);
    }

    public UserResponse getProfile(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy người dùng"));
        return userMapper.toResponse(user);
    }

    public UserResponse updateProfile(String userId, UpdateProfileRequest req) {
        User user = getActiveUser(userId);
        String phone = PhoneUtils.normalize(req.phone());

        Update update = new Update()
                .set("fullName", req.fullName().trim())
                .set("phone", phone)
                .set("organization", StringUtils.hasText(req.organization()) ? req.organization().trim() : null)
                .set("updatedAt", Instant.now());

        if (phone != null && !phone.equals(user.getPhone())) {
            userRepository.findByPhone(phone)
                    .filter(other -> !other.getId().equals(userId))
                    .ifPresent(other -> {
                        throw AppException.conflict(MongoErrors.PHONE_IN_USE);
                    });
            // SĐT mới cần xác thực lại qua OTP.
            update.set("phoneVerified", false);
        }

        User saved;
        try {
            saved = mongoTemplate.findAndModify(query(where("_id").is(userId)), update,
                    FindAndModifyOptions.options().returnNew(true), User.class);
        } catch (DuplicateKeyException e) {
            throw MongoErrors.userConflict(e);
        }
        if (saved == null) {
            throw AppException.notFound("Không tìm thấy người dùng");
        }
        return userMapper.toResponse(saved);
    }

    /**
     * Đổi mật khẩu, hoặc đặt mật khẩu lần đầu cho tài khoản SSO/OTP.
     * Thu hồi mọi phiên cũ và cấp cặp token mới để thiết bị hiện tại vẫn đăng nhập.
     */
    public AuthResponse changePassword(String userId, ChangePasswordRequest req) {
        if (!req.newPassword().equals(req.confirmPassword())) {
            throw AppException.badRequest("Mật khẩu nhập lại không khớp");
        }
        User user = getActiveUser(userId);
        UserCredential credential = credentialRepository.findById(userId).orElse(null);

        if (credential != null) {
            if (!StringUtils.hasText(req.currentPassword())
                    || !passwordEncoder.matches(req.currentPassword(), credential.getPasswordHash())) {
                throw AppException.badRequest("Mật khẩu hiện tại không đúng");
            }
            if (passwordEncoder.matches(req.newPassword(), credential.getPasswordHash())) {
                throw AppException.badRequest("Mật khẩu mới phải khác mật khẩu hiện tại");
            }
            // Compare-and-set: chỉ ghi nếu hash chưa bị request khác đổi trong lúc kiểm tra.
            var result = mongoTemplate.updateFirst(
                    query(where("_id").is(userId).and("passwordHash").is(credential.getPasswordHash())),
                    new Update().set("passwordHash", passwordEncoder.encode(req.newPassword())).set("updatedAt", Instant.now()),
                    UserCredential.class);
            if (result.getMatchedCount() == 0) {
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
                .orElseThrow(() -> AppException.notFound("Không tìm thấy người dùng"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.forbidden("Tài khoản đã bị khóa");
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
