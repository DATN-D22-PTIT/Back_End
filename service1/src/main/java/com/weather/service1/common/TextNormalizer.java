package com.weather.service1.common;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Chuẩn hóa chuỗi tìm kiếm tiếng Việt: bỏ dấu, đ -> d, chữ thường, bỏ ký tự đặc biệt.
 */
public final class TextNormalizer {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private TextNormalizer() {
    }

    /** Giống toSearchName() của database/mongodb/03_seed_weather_db.js: "Đà Nẵng" -> "da nang". */
    public static String toSearchName(String s) {
        if (s == null) {
            return "";
        }
        String n = Normalizer.normalize(s, Normalizer.Form.NFD);
        n = MARKS.matcher(n).replaceAll("").replace('đ', 'd').replace('Đ', 'D');
        return SPACES.matcher(n.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    /** Dạng dùng để so khớp: toSearchName + thay ký tự không phải chữ/số bằng khoảng trắng. */
    public static String normalize(String s) {
        return SPACES.matcher(NON_ALNUM.matcher(toSearchName(s)).replaceAll(" ")).replaceAll(" ").trim();
    }

    public static List<String> tokens(String normalized) {
        if (normalized == null || normalized.isBlank()) {
            return List.of();
        }
        return Arrays.asList(normalized.split(" "));
    }
}
