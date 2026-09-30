package com.weather.authen.repository;

import com.weather.authen.entity.RefreshToken;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.Optional;

/**
 * Các thao tác cần nguyên tử (xoay vòng, thu hồi hàng loạt) nằm ở TokenService qua MongoTemplate.
 */
public interface RefreshTokenRepository extends MongoRepository<RefreshToken, String> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    long deleteByExpiresAtBefore(Instant before);
}
