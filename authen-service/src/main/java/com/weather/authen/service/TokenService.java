package com.weather.authen.service;

import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.entity.RefreshToken;
import com.weather.authen.entity.User;
import com.weather.authen.entity.UserStatus;
import com.weather.authen.repository.RefreshTokenRepository;
import com.weather.authen.repository.UserRepository;
import com.weather.authen.util.HashUtils;
import com.weather.commons.exception.AppException;
import com.weather.security.jwt.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * Cấp access token (JWT) + refresh token (opaque, xoay vòng mỗi lần dùng).
 * <p>
 * MongoDB standalone không có transaction nhiều document, nên việc "tiêu thụ" refresh token được làm
 * nguyên tử bằng findAndModify trên chính document đó. Token hết hạn do TTL index ttl_refresh_expires dọn.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TokenService {

    private static final String TOKEN_TYPE = "Bearer";

    /**
     * Nhiều tab cùng làm mới bằng một refresh token gần như đồng thời: token vừa xoay vòng trong khoảng này
     * được coi là hợp lệ (cấp cặp token mới) thay vì bị xem là token bị đánh cắp.
     */
    @Value("${app.auth.refresh-rotation-grace:10s}")
    private Duration rotationGrace;

    private final JwtTokenProvider jwtTokenProvider;
    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final MongoTemplate mongoTemplate;
    private final UserMapper userMapper;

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
                jwtTokenProvider.getAccessTokenExpiration(), userMapper.toResponse(user));
    }

    /**
     * Đổi refresh token cũ lấy cặp token mới. Nếu phát hiện token đã bị thu hồi được dùng lại
     * (dấu hiệu bị đánh cắp) thì thu hồi toàn bộ phiên của người dùng đó.
     */
    public AuthResponse refresh(String rawRefreshToken) {
        String hash = HashUtils.sha256(rawRefreshToken);
        Instant now = Instant.now();

        // Chỉ một request thắng được việc chuyển revoked false -> true, request đồng thời còn lại bị coi là reuse.
        RefreshToken token = mongoTemplate.findAndModify(
                query(where("tokenHash").is(hash).and("revoked").is(false).and("expiresAt").gt(now)),
                new Update().set("revoked", true).set("rotatedAt", now),
                FindAndModifyOptions.options().returnNew(true),
                RefreshToken.class);

        if (token == null) {
            RefreshToken existing = refreshTokenRepository.findByTokenHash(hash)
                    .orElseThrow(() -> AppException.unauthorized("Refresh token không hợp lệ"));
            if (existing.isRevoked() && existing.getRotatedAt() != null
                    && existing.getRotatedAt().plus(rotationGrace).isAfter(now)
                    && existing.getExpiresAt().isAfter(now)) {
                // Request song song từ tab khác: không phải tấn công, cấp token mới cho phiên này.
                return issueTokensForActiveUser(existing.getUserId());
            }
            if (existing.isRevoked()) {
                log.warn("Phát hiện refresh token đã thu hồi được dùng lại, userId={}", existing.getUserId());
                revokeAll(existing.getUserId());
                throw AppException.unauthorized("Phiên đăng nhập không hợp lệ, vui lòng đăng nhập lại");
            }
            throw AppException.unauthorized("Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại");
        }

        return issueTokensForActiveUser(token.getUserId());
    }

    private AuthResponse issueTokensForActiveUser(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> AppException.unauthorized("Refresh token không hợp lệ"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.forbidden("Tài khoản đã bị khóa");
        }
        return issueTokens(user);
    }

    public void revoke(String rawRefreshToken) {
        mongoTemplate.updateFirst(
                query(where("tokenHash").is(HashUtils.sha256(rawRefreshToken))),
                new Update().set("revoked", true),
                RefreshToken.class);
    }

    public void revokeAll(String userId) {
        mongoTemplate.updateMulti(
                query(where("userId").is(userId).and("revoked").is(false)),
                new Update().set("revoked", true),
                RefreshToken.class);
    }
}
