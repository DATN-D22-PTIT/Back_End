package com.weather.chatbot.util;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Đọc và làm tròn giá trị trong các bản đồ JSON do service1 / service2 / simulation-service trả về. */
public final class ValueUtils {

    /** Xác suất mưa theo %, API có thể trả 0..1. */
    public static Long percent(Map<String, Object> map) {
        Double p = number(map, "precipitationProbability");
        return p == null ? null : Math.round(p <= 1.0 ? p * 100 : p);
    }

    public static Double number(Map<String, Object> map, String key) {
        return map.get(key) instanceof Number n ? n.doubleValue() : null;
    }

    public static Long round(Object value) {
        return value instanceof Number n ? Math.round(n.doubleValue()) : null;
    }

    public static Double round1(Object value) {
        return value instanceof Number n ? Math.round(n.doubleValue() * 10) / 10.0 : null;
    }

    /** Giá trị văn bản của khóa, "--" nếu không có. */
    public static String text(Map<String, Object> map, String key) {
        return Objects.toString(map.get(key), "--");
    }

    /** Chuỗi không rỗng, ngược lại trả fallback. */
    public static String stringOr(Object value, String fallback) {
        return value instanceof String s && !s.isBlank() ? s : fallback;
    }

    /** "2026-12-02" -> "02/12". */
    public static String shortDate(Object date) {
        String d = Objects.toString(date, "");
        return d.length() >= 10 ? d.substring(8, 10) + "/" + d.substring(5, 7) : d;
    }

    /** "2026-12-02T09:00" -> "09:00". */
    public static String clock(Object isoTime) {
        String t = Objects.toString(isoTime, "");
        return t.length() >= 16 ? t.substring(11, 16) : "";
    }

    /** Mô tả điều kiện thời tiết ({@code condition.description}), rỗng nếu không có. */
    public static String condition(Map<String, Object> map) {
        return map.get("condition") instanceof Map<?, ?> c && c.get("description") != null
                ? String.valueOf(c.get("description")) : "";
    }

    /** Chỉ đưa vào bản đồ khi giá trị có nghĩa (không null, không chuỗi rỗng). */
    public static void put(Map<String, Object> map, String key, Object value) {
        if (value != null && !(value instanceof String s && s.isBlank())) {
            map.put(key, value);
        }
    }

    public static void add(List<String> parts, String part) {
        if (!part.isEmpty()) {
            parts.add(part);
        }
    }

    /** Nối thêm một dòng (bỏ qua dòng rỗng). */
    public static void append(StringBuilder sb, String line) {
        if (!line.isEmpty()) {
            if (!sb.isEmpty()) {
                sb.append('\n');
            }
            sb.append(line);
        }
    }

    private ValueUtils() {
    }
}
