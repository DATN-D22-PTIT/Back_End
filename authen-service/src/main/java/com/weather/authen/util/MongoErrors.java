package com.weather.authen.util;

import com.weather.authen.config.MongoIndexInitializer;
import com.weather.commons.exception.AppException;
import org.springframework.dao.DuplicateKeyException;

/**
 * Chuyển lỗi trùng khóa (E11000) của MongoDB thành lỗi nghiệp vụ thân thiện.
 */
public final class MongoErrors {

    public static final String EMAIL_IN_USE = "Email đã được sử dụng";
    public static final String PHONE_IN_USE = "Số điện thoại đã được sử dụng";

    private MongoErrors() {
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
