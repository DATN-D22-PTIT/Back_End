package com.weather.service1.util;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Kiểm tra chuỗi từ nguồn ngoài: loại tên chữ Hán hoặc tên gọi nước ngoài cho Hoàng Sa / Trường Sa.
 */
public final class SovereigntyUtils {

    /** Chữ Hán / Kana / Hangul / Bopomofo. */
    private static final Pattern CJK =
            Pattern.compile("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}\\p{IsBopomofo}]");

    /** So khớp nguyên cụm từ trên chuỗi đã chuẩn hóa (không dấu, chữ thường). */
    private static final List<String> BANNED = List.of(
            "sansha", "xisha", "nansha", "zhongsha", "hainan", "china", "chinese", "prc",
            "taiwan", "trung quoc", "dai loan",
            "paracel", "paracels", "spratly", "spratlys", "woody island", "yongxing", "pattle", "nanhai",
            // Tên Hán-Việt của các đơn vị do Trung Quốc đặt. "Tây Sa", "Nam Sa", "Hải Nam" đứng riêng có thể là địa danh
            // Việt Nam (Tây Sa Huỳnh, Nậm Sa, xã Hải Nam) nên chỉ chặn khi đi cùng "quần đảo" / "thành phố" / "Hải Nam".
            "tam sa", "thanh pho tam sa",
            "quan dao tay sa", "quan dao nam sa", "quan dao trung sa", "quan dao dong sa",
            "tay sa hai nam", "nam sa hai nam", "trung sa hai nam",
            "tinh hai nam", "dao hai nam", "vinh hung dao", "dao vinh hung");

    private SovereigntyUtils() {
    }

    /** true nếu chuỗi an toàn để hiển thị (không chữ Hán, không tên gọi bị cấm). */
    public static boolean isClean(String text) {
        if (text == null || text.isEmpty()) {
            return true;
        }
        if (CJK.matcher(text).find()) {
            return false;
        }
        String n = " " + TextUtils.normalize(text) + " ";
        for (String banned : BANNED) {
            if (n.contains(" " + banned + " ")) {
                return false;
            }
        }
        return true;
    }
}
