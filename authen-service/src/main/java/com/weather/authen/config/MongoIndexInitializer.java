package com.weather.authen.config;

import com.weather.authen.entity.OtpCode;
import com.weather.authen.entity.RefreshToken;
import com.weather.authen.entity.SocialAccount;
import com.weather.authen.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;
import org.springframework.stereotype.Component;

/**
 * Tạo index cho weather_auth_db khi khởi động (idempotent). Đây là nguồn chuẩn về index của authen-service,
 * spring.data.mongodb.auto-index-creation=false. Tên index phải khớp với script mongosh trong database/.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class MongoIndexInitializer implements ApplicationRunner {

    public static final String UX_USERS_EMAIL = "ux_users_email";
    public static final String UX_USERS_PHONE = "ux_users_phone";
    public static final String IX_USERS_STATUS = "ix_users_status";
    public static final String UX_SOCIAL_PROVIDER_UID = "ux_social_provider_uid";
    public static final String IX_SOCIAL_USER = "ix_social_user";
    public static final String UX_REFRESH_TOKEN_HASH = "ux_refresh_token_hash";
    public static final String IX_REFRESH_USER = "ix_refresh_user";
    public static final String TTL_REFRESH_EXPIRES = "ttl_refresh_expires";
    public static final String IX_OTP_PHONE_CREATED = "ix_otp_phone_created";
    public static final String TTL_OTP_EXPIRES = "ttl_otp_expires";

    /** Giữ bản ghi OTP thêm 1 giờ sau khi hết hạn để phục vụ kiểm tra gửi lại / tra soát. */
    private static final long OTP_TTL_AFTER_EXPIRE_SECONDS = 3600;

    private final MongoTemplate mongoTemplate;

    @Override
    public void run(ApplicationArguments args) {
        ensureIndexes();
    }

    public void ensureIndexes() {
        IndexOperations users = mongoTemplate.indexOps(User.class);
        // Partial filter: chỉ các document có email/phone kiểu string mới tham gia unique (cho phép nhiều null).
        users.ensureIndex(new Index().on("email", Sort.Direction.ASC).unique().named(UX_USERS_EMAIL)
                .partial(PartialIndexFilter.of(new Document("email", new Document("$type", "string")))));
        users.ensureIndex(new Index().on("phone", Sort.Direction.ASC).unique().named(UX_USERS_PHONE)
                .partial(PartialIndexFilter.of(new Document("phone", new Document("$type", "string")))));
        users.ensureIndex(new Index().on("status", Sort.Direction.ASC).named(IX_USERS_STATUS));

        IndexOperations social = mongoTemplate.indexOps(SocialAccount.class);
        social.ensureIndex(new Index().on("provider", Sort.Direction.ASC).on("providerUserId", Sort.Direction.ASC)
                .unique().named(UX_SOCIAL_PROVIDER_UID));
        social.ensureIndex(new Index().on("userId", Sort.Direction.ASC).named(IX_SOCIAL_USER));

        IndexOperations refresh = mongoTemplate.indexOps(RefreshToken.class);
        refresh.ensureIndex(new Index().on("tokenHash", Sort.Direction.ASC).unique().named(UX_REFRESH_TOKEN_HASH));
        refresh.ensureIndex(new Index().on("userId", Sort.Direction.ASC).named(IX_REFRESH_USER));
        refresh.ensureIndex(new Index().on("expiresAt", Sort.Direction.ASC).expire(0).named(TTL_REFRESH_EXPIRES));

        IndexOperations otp = mongoTemplate.indexOps(OtpCode.class);
        otp.ensureIndex(new Index().on("phone", Sort.Direction.ASC).on("createdAt", Sort.Direction.DESC)
                .named(IX_OTP_PHONE_CREATED));
        otp.ensureIndex(new Index().on("expiresAt", Sort.Direction.ASC).expire(OTP_TTL_AFTER_EXPIRE_SECONDS)
                .named(TTL_OTP_EXPIRES));

        log.info("Đã kiểm tra/tạo index MongoDB cho database {}", mongoTemplate.getDb().getName());
    }
}
