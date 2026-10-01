package com.weather.authen.repository;

import com.weather.authen.model.OtpCode;

import java.util.Optional;

/**
 * Thao tác nguyên tử trên một document otp_codes: đếm lần nhập sai ($inc) và tiêu thụ mã (consumed false -> true),
 * nên các request đồng thời không thể vượt quá max-attempts hay dùng một mã hai lần.
 */
public interface OtpCodeRepositoryCustom {

    /** Vô hiệu hóa mọi mã còn hiệu lực (consumed = false) của số điện thoại. */
    void consumeAllActive(String phone);

    /** $inc attempts 1 trên mã chưa tiêu thụ rồi trả document sau cập nhật; rỗng nếu mã đã bị tiêu thụ. */
    Optional<OtpCode> incrementAttempts(String otpId);

    /**
     * Tiêu thụ nguyên tử: chỉ thành công nếu mã chưa dùng và attempts &lt; {@code maxAttempts}
     * (tính cả request đồng thời).
     */
    boolean consumeIfUsable(String otpId, int maxAttempts);

    /** Đánh dấu mã đã tiêu thụ (hết hạn / quá số lần thử). */
    void consume(String otpId);
}
