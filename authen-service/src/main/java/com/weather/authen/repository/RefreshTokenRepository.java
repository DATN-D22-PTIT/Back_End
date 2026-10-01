package com.weather.authen.repository;

import com.weather.authen.model.RefreshToken;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

/**
 * Các thao tác cần nguyên tử (xoay vòng, thu hồi hàng loạt) nằm ở fragment {@link RefreshTokenRepositoryCustom}.
 */
public interface RefreshTokenRepository extends MongoRepository<RefreshToken, String>, RefreshTokenRepositoryCustom {

    Optional<RefreshToken> findByTokenHash(String tokenHash);
}
