package com.weather.authen.config;

import com.mongodb.MongoCommandException;
import com.weather.authen.model.AuditLog;
import com.weather.authen.model.OtpCode;
import com.weather.authen.model.RefreshToken;
import com.weather.authen.model.SocialAccount;
import com.weather.authen.model.User;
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

import java.util.Set;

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
    public static final String IX_USERS_ROLES = "ix_users_roles";
    public static final String IX_USERS_CREATED = "ix_users_created";
    public static final String UX_SOCIAL_PROVIDER_UID = "ux_social_provider_uid";
    public static final String IX_SOCIAL_USER = "ix_social_user";
    public static final String UX_REFRESH_TOKEN_HASH = "ux_refresh_token_hash";
    public static final String IX_REFRESH_USER = "ix_refresh_user";
    public static final String TTL_REFRESH_EXPIRES = "ttl_refresh_expires";
    public static final String IX_OTP_PHONE_CREATED = "ix_otp_phone_created";
    public static final String TTL_OTP_EXPIRES = "ttl_otp_expires";
    public static final String IX_AUDIT_USER_TIME = "ix_audit_user_time";
    public static final String IX_AUDIT_ACTION_TIME = "ix_audit_action_time";
    public static final String IX_AUDIT_TARGET = "ix_audit_target";
    public static final String TTL_AUDIT_CREATED = "ttl_audit_created";

    /** Giữ bản ghi OTP thêm 1 giờ sau khi hết hạn để phục vụ kiểm tra gửi lại / tra soát. */
    private static final long OTP_TTL_AFTER_EXPIRE_SECONDS = 3600;
    /** Mã lỗi MongoDB khi index cùng tên đã có với tùy chọn khác (IndexOptionsConflict / IndexKeySpecsConflict). */
    private static final Set<Integer> INDEX_CONFLICT_CODES = Set.of(85, 86);

    private final MongoTemplate mongoTemplate;
    private final AppProperties appProperties;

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
        // Lọc theo vai trò / đếm ADMIN đang hoạt động; danh sách quản trị mặc định sắp theo ngày tạo.
        users.ensureIndex(new Index().on("roles.role", Sort.Direction.ASC).named(IX_USERS_ROLES));
        users.ensureIndex(new Index().on("createdAt", Sort.Direction.DESC).named(IX_USERS_CREATED));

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

        IndexOperations audit = mongoTemplate.indexOps(AuditLog.class);
        audit.ensureIndex(new Index().on("userId", Sort.Direction.ASC).on("createdAt", Sort.Direction.DESC)
                .named(IX_AUDIT_USER_TIME));
        audit.ensureIndex(new Index().on("action", Sort.Direction.ASC).on("createdAt", Sort.Direction.DESC)
                .named(IX_AUDIT_ACTION_TIME));
        audit.ensureIndex(new Index().on("targetEntity", Sort.Direction.ASC).on("targetId", Sort.Direction.ASC)
                .on("createdAt", Sort.Direction.DESC).named(IX_AUDIT_TARGET));
        // TTL cũng phục vụ sắp createdAt giảm dần của trang nhật ký.
        ensureTtlIndex(audit, mongoTemplate.getCollectionName(AuditLog.class), "createdAt", TTL_AUDIT_CREATED,
                appProperties.getAudit().getRetention().toSeconds());

        log.info("Đã kiểm tra/tạo index MongoDB cho database {}", mongoTemplate.getDb().getName());
    }

    /**
     * Tạo TTL index; index cùng tên đã có với TTL khác (vd. đổi app.audit.retention, hoặc script mongosh tạo với giá trị
     * mặc định) thì chỉnh expireAfterSeconds bằng collMod thay vì báo lỗi.
     */
    private void ensureTtlIndex(IndexOperations ops, String collection, String field, String name, long seconds) {
        try {
            ops.ensureIndex(new Index().on(field, Sort.Direction.ASC).expire(seconds).named(name));
        } catch (RuntimeException e) {
            if (!isIndexConflict(e)) {
                throw e;
            }
            mongoTemplate.getDb().runCommand(new Document("collMod", collection)
                    .append("index", new Document("name", name).append("expireAfterSeconds", seconds)));
            log.info("Đã chỉnh TTL của {}.{} thành {} giây", collection, name, seconds);
        }
    }

    private static boolean isIndexConflict(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof MongoCommandException mce && INDEX_CONFLICT_CODES.contains(mce.getErrorCode())) {
                return true;
            }
        }
        return false;
    }
}
