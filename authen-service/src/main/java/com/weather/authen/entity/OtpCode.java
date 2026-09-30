package com.weather.authen.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Mã OTP gửi qua SMS để đăng nhập bằng số điện thoại. Chỉ lưu hash của mã.
 * TTL index ttl_otp_expires xóa bản ghi 1 giờ sau khi hết hạn.
 */
@Document(collection = "otp_codes")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OtpCode {

    @Id
    private String id;

    private String phone;

    private String codeHash;

    private Instant expiresAt;

    private int attempts;

    private boolean consumed;

    private Instant createdAt;
}
