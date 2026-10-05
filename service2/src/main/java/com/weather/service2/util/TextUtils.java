package com.weather.service2.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Chuẩn hóa chuỗi tìm kiếm tiếng Việt: bỏ dấu, đ -> d, chữ thường (giống searchName đã seed trong MongoDB). */
public final class TextUtils {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private TextUtils() {
    }

    /** "Đà Nẵng" -> "da nang". */
    public static String toSearchName(String s) {
        if (s == null) {
            return "";
        }
        String n = Normalizer.normalize(s, Normalizer.Form.NFD);
        n = MARKS.matcher(n).replaceAll("").replace('đ', 'd').replace('Đ', 'D');
        return SPACES.matcher(n.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }
}
