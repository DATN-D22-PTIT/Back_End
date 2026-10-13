package com.weather.authen.util;

import com.weather.authen.constant.HttpHeaderNames;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;

/**
 * Đọc thông tin client từ request HTTP (ghi nhật ký).
 */
public final class RequestUtils {

    /** IPv6 dài nhất 45 ký tự; giá trị dài hơn (header giả) bị cắt. */
    private static final int MAX_IP_LENGTH = 64;
    private static final String UNKNOWN = "unknown";

    private RequestUtils() {
    }

    /**
     * IP của client: giá trị đầu tiên của X-Forwarded-For (api-gateway gắn) nếu có, không thì địa chỉ kết nối.
     * Khi chạy với server.forward-headers-strategy=framework, Spring đã thay remoteAddr bằng giá trị này và ẩn header.
     */
    public static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader(HttpHeaderNames.X_FORWARDED_FOR);
        if (StringUtils.hasText(forwarded)) {
            String first = forwarded.split(",")[0].trim();
            if (!first.isEmpty() && !UNKNOWN.equalsIgnoreCase(first)) {
                return truncate(first, MAX_IP_LENGTH);
            }
        }
        return truncate(request.getRemoteAddr(), MAX_IP_LENGTH);
    }

    /** User-Agent cắt còn tối đa {@code maxLength} ký tự; null nếu không có. */
    public static String userAgent(HttpServletRequest request, int maxLength) {
        String ua = request.getHeader(HttpHeaders.USER_AGENT);
        return StringUtils.hasText(ua) ? truncate(ua.trim(), maxLength) : null;
    }

    private static String truncate(String value, int maxLength) {
        return value != null && value.length() > maxLength ? value.substring(0, maxLength) : value;
    }
}
