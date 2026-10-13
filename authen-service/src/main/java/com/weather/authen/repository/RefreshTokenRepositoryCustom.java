package com.weather.authen.repository;

import com.weather.authen.model.RefreshToken;

import java.time.Instant;
import java.util.Optional;

/**
 * Thao tác nguyên tử trên refresh_tokens. MongoDB standalone không có transaction nhiều document, nên việc
 * "tiêu thụ" refresh token được làm bằng findAndModify trên chính document đó.
 */
public interface RefreshTokenRepositoryCustom {

    /**
     * Xoay vòng: chuyển revoked false -> true (kèm rotatedAt) nếu token còn hạn rồi trả document sau cập nhật.
     * Chỉ một request đồng thời thắng; rỗng nếu token không tồn tại, đã thu hồi hoặc đã hết hạn.
     */
    Optional<RefreshToken> rotate(String tokenHash, Instant now);

    /** Thu hồi token theo hash (đăng xuất) rồi trả document trước khi cập nhật; rỗng nếu không có token. */
    Optional<RefreshToken> revokeByTokenHash(String tokenHash);

    /** Thu hồi mọi token còn hiệu lực của user. */
    void revokeAllActive(String userId);
}
