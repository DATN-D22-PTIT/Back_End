package com.weather.authen.repository;

import com.weather.authen.model.OtpCode;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

/**
 * Các thao tác cần nguyên tử (đếm lần thử, tiêu thụ mã) nằm ở fragment {@link OtpCodeRepositoryCustom}.
 */
public interface OtpCodeRepository extends MongoRepository<OtpCode, String>, OtpCodeRepositoryCustom {

    Optional<OtpCode> findFirstByPhoneOrderByCreatedAtDesc(String phone);

    Optional<OtpCode> findFirstByPhoneAndConsumedFalseOrderByCreatedAtDesc(String phone);
}
