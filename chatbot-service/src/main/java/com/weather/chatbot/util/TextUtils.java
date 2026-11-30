package com.weather.chatbot.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Chuẩn hóa tiếng Việt để khớp từ khóa và địa danh. */
public final class TextUtils {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    /** Không dấu, chữ thường, gộp khoảng trắng (giữ dấu câu). */
    public static String normalize(String input) {
        if (input == null) {
            return "";
        }
        String s = Normalizer.normalize(input.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD);
        return MARKS.matcher(s).replaceAll("").toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    /** Chỉ còn chữ và số không dấu, cách nhau một khoảng trắng. */
    public static String words(String input) {
        return normalize(input).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** Chữ thường, giữ dấu tiếng Việt (dạng NFC), chỉ còn chữ và số. */
    public static String accentedWords(String input) {
        if (input == null) {
            return "";
        }
        return Normalizer.normalize(input, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** true nếu người dùng gõ có dấu tiếng Việt. */
    public static boolean hasDiacritics(String input) {
        return !accentedWords(input).equals(words(input));
    }

    private TextUtils() {
    }
}
