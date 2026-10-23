package com.weather.authen.service.impl;

import com.weather.authen.config.AppProperties;
import com.weather.authen.constant.AuditKeys;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.model.AuditAction;
import com.weather.authen.model.AuditEvent;
import com.weather.authen.model.RefreshToken;
import com.weather.authen.model.User;
import com.weather.authen.model.UserStatus;
import com.weather.authen.repository.RefreshTokenRepository;
import com.weather.authen.repository.UserRepository;
import com.weather.authen.service.AuditLogService;
import com.weather.authen.service.TokenService;
import com.weather.authen.service.UserProfileService;
import com.weather.authen.util.HashUtils;
import com.weather.commons.exception.AppException;
import com.weather.security.jwt.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;

import static com.weather.authen.util.AuditUtils.details;

/**
 * Cấp access token (JWT) + refresh token (opaque, xoay vòng mỗi lần dùng).
 * <p>
 * MongoDB standalone không có transaction nhiều document, nên việc "tiêu thụ" refresh token được làm
 * nguyên tử bằng findAndModify trên chính document đó. Token hết hạn do TTL index ttl_refresh_expires dọn.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TokenServiceImpl implements TokenService {

    private static final String TOKEN_TYPE = "Bearer";
    private static final String ACCOUNT_LOCKED = "auth.account.locked";

    private final JwtTokenProvider jwtTokenProvider;
    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final UserProfileService userProfileService;
    private final AuditLogService auditLogService;
    private final AppProperties appProperties;

    @Override
    public AuthResponse issueTokens(User user) {
        String accessToken = jwtTokenProvider.generateAccessToken(
                user.getId(), user.getEmail(), user.getFullName(), user.roleNames());

        String rawRefresh = HashUtils.randomToken(48);
        refreshTokenRepository.insert(RefreshToken.builder()
                .userId(user.getId())
                .tokenHash(HashUtils.sha256(rawRefresh))
                .expiresAt(Instant.now().plusSeconds(jwtTokenProvider.getRefreshTokenExpiration()))
                .revoked(false)
                .createdAt(Instant.now())
                .build());

        return new AuthResponse(accessToken, rawRefresh, TOKEN_TYPE,
                jwtTokenProvider.getAccessTokenExpiration(), userProfileService.buildResponse(user));
    }

    @Override
    public AuthResponse refresh(String rawRefreshToken) {
        String hash = HashUtils.sha256(rawRefreshToken);
        Instant now = Instant.now();

        // Chỉ một request thắng được việc chuyển revoked false -> true, request đồng thời còn lại bị coi là reuse.
        RefreshToken token = refreshTokenRepository.rotate(hash, now).orElse(null);

        if (token == null) {
            RefreshToken existing = refreshTokenRepository.findByTokenHash(hash)
                    .orElseThrow(() -> AppException.unauthorized("auth.refreshToken.invalid"));
            // Khóa tài khoản thu hồi mọi refresh token: báo rõ "đã bị khóa" thay vì coi là token bị đánh cắp.
            if (isLocked(existing.getUserId())) {
                throw AppException.unauthorized(ACCOUNT_LOCKED);
            }
            if (existing.isRevoked() && existing.getRotatedAt() != null
                    && existing.getRotatedAt().plus(appProperties.getAuth().getRefreshRotationGrace()).isAfter(now)
                    && existing.getExpiresAt().isAfter(now)) {
                // Request song song từ tab khác: không phải tấn công, cấp token mới cho phiên này.
                return issueTokensForActiveUser(existing.getUserId());
            }
            if (existing.isRevoked()) {
                log.warn("Phát hiện refresh token đã thu hồi được dùng lại, userId={}", existing.getUserId());
                revokeAll(existing.getUserId());
                throw AppException.unauthorized("auth.session.invalid");
            }
            throw AppException.unauthorized("auth.session.expired");
        }

        return issueTokensForActiveUser(token.getUserId());
    }

    private AuthResponse issueTokensForActiveUser(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> AppException.unauthorized("auth.refreshToken.invalid"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.unauthorized(ACCOUNT_LOCKED);
        }
        return issueTokens(user);
    }

    private boolean isLocked(String userId) {
        return userRepository.findById(userId).map(u -> u.getStatus() == UserStatus.LOCKED).orElse(false);
    }

    @Override
    public void revoke(String rawRefreshToken) {
        refreshTokenRepository.revokeByTokenHash(HashUtils.sha256(rawRefreshToken))
                .ifPresent(token -> auditLogService.record(AuditEvent.builder()
                        .userId(token.getUserId())
                        .action(AuditAction.LOGOUT)
                        .success()
                        .after(details(AuditKeys.ALL_DEVICES, false))
                        .build()));
    }

    @Override
    public void revokeAll(String userId) {
        refreshTokenRepository.revokeAllActive(userId);
    }

    @Override
    public void logoutAll(String userId) {
        revokeAll(userId);
        auditLogService.record(AuditEvent.builder()
                .userId(userId)
                .action(AuditAction.LOGOUT)
                .success()
                .after(details(AuditKeys.ALL_DEVICES, true))
                .build());
    }
}
