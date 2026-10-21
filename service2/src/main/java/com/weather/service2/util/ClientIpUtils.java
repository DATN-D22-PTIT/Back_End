package com.weather.service2.util;

import java.util.Collection;

/** Xác định IP client cho rate limit mà client không giả được bằng header. */
public final class ClientIpUtils {

    public static final String X_FORWARDED_FOR = "X-Forwarded-For";
    /** Khóa dùng khi không có địa chỉ kết nối. */
    public static final String UNKNOWN = "unknown";

    private ClientIpUtils() {
    }

    /**
     * IP client = địa chỉ kết nối ({@code remoteAddr}). Chỉ khi kết nối đến từ một proxy tin cậy ({@code trustedProxies}, so
     * khớp đúng chuỗi) mới lấy hop CUỐI (khác rỗng) của X-Forwarded-For: đó là địa chỉ mà chính proxy đó nhìn thấy và nối
     * vào; các hop phía trước do client tự gửi nên không tin. Kết nối trực tiếp từ client: bỏ qua X-Forwarded-For.
     */
    public static String clientIp(String remoteAddr, String forwardedFor, Collection<String> trustedProxies) {
        String remote = remoteAddr == null || remoteAddr.isBlank() ? null : remoteAddr.trim();
        if (remote != null && trustedProxies != null && trustedProxies.contains(remote)
                && forwardedFor != null && !forwardedFor.isBlank()) {
            String[] hops = forwardedFor.split(",");
            for (int i = hops.length - 1; i >= 0; i--) {
                String hop = hops[i].trim();
                if (!hop.isEmpty()) {
                    return hop;
                }
            }
        }
        return remote == null ? UNKNOWN : remote;
    }
}
