package com.weather.service1.util;

import com.weather.service1.model.CommuteWindow;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Khung giờ đi làm dạng "HH:mm-HH:mm" (danh sách cách nhau bởi dấu phẩy, vd. tham số commute=07:00-09:00,17:00-19:00).
 */
public final class CommuteWindowUtils {

    /** Giờ "HH:mm" từ 00:00 tới 23:59 (đúng 2 chữ số mỗi phần). */
    private static final Pattern HH_MM = Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]");

    private CommuteWindowUtils() {
    }

    /** "07:00-09:00,17:00-19:00" -> các khung theo thứ tự; phần tử sai định dạng -> IllegalArgumentException. */
    public static List<CommuteWindow> parse(String spec) {
        List<CommuteWindow> out = new ArrayList<>();
        for (String part : spec.split(",", -1)) {
            String[] range = part.trim().split("-", -1);
            if (range.length != 2) {
                throw new IllegalArgumentException("Khung giờ không hợp lệ: " + part);
            }
            out.add(new CommuteWindow(range[0].trim(), range[1].trim()));
        }
        return out;
    }

    /** "HH:mm" -> giờ địa phương; sai định dạng -> IllegalArgumentException. */
    public static LocalTime time(String hhmm) {
        if (hhmm == null || !HH_MM.matcher(hhmm).matches()) {
            throw new IllegalArgumentException("Giờ không hợp lệ: " + hhmm);
        }
        return LocalTime.parse(hhmm);
    }

    /** true nếu start, end đúng định dạng và start < end. */
    public static boolean isValid(CommuteWindow w) {
        try {
            return w != null && time(w.start()).isBefore(time(w.end()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Nhãn hiển thị "07:00–09:00". */
    public static String label(CommuteWindow w) {
        return w.start() + "–" + w.end();
    }
}
