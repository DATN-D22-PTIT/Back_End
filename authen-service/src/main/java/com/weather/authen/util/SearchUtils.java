package com.weather.authen.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Dựng biểu thức regex cho ô tìm kiếm của trang quản trị (MongoDB $regex), không cần lưu thêm trường bỏ dấu.
 */
public final class SearchUtils {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern NON_DIGITS = Pattern.compile("\\D");
    private static final Pattern PHONE_LIKE = Pattern.compile("^[0-9\\s+().-]+$");
    private static final Pattern OBJECT_ID = Pattern.compile("^[0-9a-fA-F]{24}$");
    private static final String REGEX_SPECIALS = "\\^$.|?*+()[]{}";

    /** Mọi biến thể có dấu của các chữ cái tiếng Việt (chữ thường; chữ hoa được thêm khi dựng regex). */
    private static final Map<Character, String> VARIANTS = Map.of(
            'a', "aàáạảãâầấậẩẫăằắặẳẵ",
            'e', "eèéẹẻẽêềếệểễ",
            'i', "iìíịỉĩ",
            'o', "oòóọỏõôồốộổỗơờớợởỡ",
            'u', "uùúụủũưừứựửữ",
            'y', "yỳýỵỷỹ",
            'd', "dđ");

    private SearchUtils() {
    }

    /**
     * Regex khớp {@code text} không phân biệt hoa thường và dấu tiếng Việt: "nguyen van" và "Nguyễn Văn" đều khớp
     * "Nguyễn Văn A". Khoảng trắng liên tiếp khớp một hoặc nhiều khoảng trắng; ký tự đặc biệt của regex được escape.
     */
    public static String accentInsensitiveRegex(String text) {
        String base = SPACES.matcher(stripAccents(text).toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
        StringBuilder sb = new StringBuilder();
        for (char c : base.toCharArray()) {
            String variants = VARIANTS.get(c);
            if (variants != null) {
                sb.append('[').append(variants).append(variants.toUpperCase(Locale.ROOT)).append(']');
            } else if (c == ' ') {
                sb.append("\\s+");
            } else {
                appendEscaped(sb, c);
            }
        }
        return sb.toString();
    }

    /** Regex khớp đúng chuỗi {@code text} (escape mọi ký tự đặc biệt). */
    public static String literalRegex(String text) {
        StringBuilder sb = new StringBuilder();
        for (char c : text.toCharArray()) {
            appendEscaped(sb, c);
        }
        return sb.toString();
    }

    /**
     * Phần chữ số dùng để tìm theo SĐT (lưu dạng +84...): bỏ ký tự không phải số và số 0 đầu ("0987 654" -> "987654").
     * Trả null nếu {@code text} không giống SĐT (có ký tự ngoài số, khoảng trắng, + - . ( )) hoặc còn ít hơn
     * {@code minDigits} chữ số.
     */
    public static String phoneDigits(String text, int minDigits) {
        if (!PHONE_LIKE.matcher(text).matches()) {
            return null;
        }
        String digits = NON_DIGITS.matcher(text).replaceAll("");
        if (digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        return digits.length() >= minDigits ? digits : null;
    }

    /** true nếu {@code text} có dạng ObjectId (24 ký tự hex). */
    public static boolean looksLikeObjectId(String text) {
        return OBJECT_ID.matcher(text).matches();
    }

    /** Bỏ dấu tiếng Việt, đ -> d. */
    public static String stripAccents(String text) {
        String n = Normalizer.normalize(text, Normalizer.Form.NFD);
        return MARKS.matcher(n).replaceAll("").replace('đ', 'd').replace('Đ', 'D');
    }

    private static void appendEscaped(StringBuilder sb, char c) {
        if (REGEX_SPECIALS.indexOf(c) >= 0) {
            sb.append('\\');
        }
        sb.append(c);
    }
}
