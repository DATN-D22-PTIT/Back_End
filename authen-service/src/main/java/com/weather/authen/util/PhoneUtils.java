package com.weather.authen.util;

/**
 * Chuẩn hóa số điện thoại Việt Nam về dạng E.164 (+84xxxxxxxxx).
 */
public final class PhoneUtils {

    /** Chấp nhận 0xxxxxxxxx, 84xxxxxxxxx, +84xxxxxxxxx (đầu số di động 3/5/7/8/9). */
    public static final String VN_PHONE_REGEX = "^(\\+?84|0)(3|5|7|8|9)\\d{8}$";

    private PhoneUtils() {
    }

    public static boolean looksLikePhone(String value) {
        return value != null && normalizeRaw(value).matches(VN_PHONE_REGEX);
    }

    public static String normalize(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String p = normalizeRaw(phone);
        if (p.startsWith("+84")) {
            return p;
        }
        if (p.startsWith("84")) {
            return "+" + p;
        }
        if (p.startsWith("0")) {
            return "+84" + p.substring(1);
        }
        return p;
    }

    /** Hiển thị dạng che: +8498****321 */
    public static String mask(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 5) + "****" + phone.substring(phone.length() - 3);
    }

    private static String normalizeRaw(String value) {
        return value.replaceAll("[\\s.\\-()]", "");
    }
}
