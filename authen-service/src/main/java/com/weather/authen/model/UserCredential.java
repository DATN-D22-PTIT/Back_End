package com.weather.authen.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;

/**
 * Mật khẩu được tách riêng khỏi users (_id = userId). Tài khoản chỉ đăng nhập qua SSO/OTP sẽ không có bản ghi này.
 */
@Document(collection = "user_credentials")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserCredential {

    /** Hex của users._id, lưu dạng string (không chuyển sang ObjectId). */
    @MongoId(FieldType.STRING)
    private String userId;

    private String passwordHash;

    /** Số lần nhập sai mật khẩu liên tiếp (về 0 khi đăng nhập đúng hoặc khi bị khóa tạm). */
    private Integer failedAttempts;

    /** Khóa đăng nhập bằng mật khẩu tới thời điểm này sau quá nhiều lần sai (null = không khóa). */
    private Instant lockedUntil;

    private Instant updatedAt;
}
