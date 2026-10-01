package com.weather.authen.util;

import com.weather.authen.config.MongoIndexInitializer;
import com.weather.commons.exception.AppException;
import org.springframework.dao.DuplicateKeyException;

/**
 * Chuyển lỗi trùng khóa (E11000) của MongoDB thành lỗi nghiệp vụ thân thiện.
 */
public final class MongoErrorUtils {

    /** Khóa message i18n (i18n/messages*.properties). */
    public static final String EMAIL_IN_USE = "auth.email.exists";
    public static final String PHONE_IN_USE = "auth.phone.exists";

    private MongoErrorUtils() {
    }

    /** Thông báo E11000 chứa tên index bị vi phạm, ví dụ "index: ux_users_email dup key". */
    public static boolean violates(DuplicateKeyException e, String indexName) {
        String msg = e.getMessage();
        return msg != null && msg.contains(indexName);
    }

    /** Lỗi trùng email/SĐT khi ghi collection users. */
    public static AppException userConflict(DuplicateKeyException e) {
        return violates(e, MongoIndexInitializer.UX_USERS_PHONE)
                ? AppException.conflict(PHONE_IN_USE)
                : AppException.conflict(EMAIL_IN_USE);
    }
}
