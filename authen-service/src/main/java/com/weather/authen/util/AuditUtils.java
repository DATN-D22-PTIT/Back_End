package com.weather.authen.util;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Dựng chi tiết before / after của nhật ký.
 */
public final class AuditUtils {

    private AuditUtils() {
    }

    /**
     * Map từ các cặp khóa / giá trị theo thứ tự truyền vào: {@code details("method", "OTP", "phone", null)}.
     * Giá trị null được giữ (vd. tổ chức bị xóa khi cập nhật hồ sơ), khác Map.of.
     */
    public static Map<String, Object> details(Object... keyValues) {
        if (keyValues.length % 2 != 0) {
            throw new IllegalArgumentException("keyValues phải là các cặp khóa / giá trị");
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }
}
