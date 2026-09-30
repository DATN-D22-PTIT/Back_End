package com.weather.authen.repository;

import com.weather.authen.entity.OtpCode;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

/**
 * Các thao tác cần nguyên tử (đếm lần thử, tiêu thụ mã) nằm ở OtpService qua MongoTemplate.
 */
public interface OtpCodeRepository extends MongoRepository<OtpCode, String> {

    Optional<OtpCode> findFirstByPhoneOrderByCreatedAtDesc(String phone);

    Optional<OtpCode> findFirstByPhoneAndConsumedFalseOrderByCreatedAtDesc(String phone);
}
