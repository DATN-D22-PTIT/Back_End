package com.weather.chatbot.component;

import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Dựng câu trả lời từ dữ liệu thật của service1 / service2. Mọi số liệu giữ nguyên như API trả về. */
@Component
@RequiredArgsConstructor
public class ReplyComposer {

    private static final int MAX_LINES = 5;

    private final MessageSource messageSource;

    public String text(String key, String locale, Object... args) {
        // Số truyền vào dạng chuỗi để MessageFormat không chèn dấu phân cách hàng nghìn.
        Object[] values = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            values[i] = String.valueOf(args[i]);
        }
        return messageSource.getMessage(key, values, key,
                "en".equalsIgnoreCase(locale) ? Locale.ENGLISH : Locale.forLanguageTag("vi"));
    }

    public String current(String place, Map<String, Object> item, String locale) {
        return text("chat.reply.current", locale, place, value(item, "temperature"), value(item, "humidity"),
                value(item, "precipitationMm"), value(item, "windSpeed"));
    }

    public String day(String place, String dayLabelKey, Map<String, Object> day, String locale) {
        Object probability = day.get("precipitationProbability");
        String percent = probability instanceof Number n
                ? String.valueOf(Math.round(n.doubleValue() <= 1.0 ? n.doubleValue() * 100 : n.doubleValue()))
                : "--";
        return text("chat.reply.day", locale, text(dayLabelKey, locale), value(day, "date"), place,
                value(day, "tempMin"), value(day, "tempMax"), value(day, "precipitationSum"), percent,
                value(day, "humidityAvg"), value(day, "windSpeedAvg"));
    }

    public String days(String place, List<Map<String, Object>> days, String locale) {
        StringBuilder sb = new StringBuilder(text("chat.reply.days.header", locale, place));
        for (Map<String, Object> d : days) {
            sb.append('\n').append(text("chat.reply.days.line", locale, value(d, "date"), value(d, "tempMin"),
                    value(d, "tempMax"), value(d, "precipitationSum")));
        }
        return sb.toString();
    }

    public String airQuality(String place, Map<String, Object> data, String locale) {
        Map<String, Object> current = map(data.get("current"));
        if (current.get("aqi") == null) {
            return text("chat.reply.air.none", locale, place);
        }
        return text("chat.reply.air", locale, place, value(current, "aqi"), value(current, "levelLabel"),
                value(current, "pm25"), value(current, "pm10"));
    }

    /** provinceCode null = cả nước. */
    public String advisories(Map<String, Object> data, String provinceCode, String place, String locale) {
        List<Map<String, Object>> items = list(data.get("items")).stream()
                .filter(i -> provinceCode == null || provinceCode.equals(i.get("regionCode")))
                .toList();
        String area = provinceCode == null ? text("chat.reply.nationwide", locale) : place;
        if (items.isEmpty()) {
            return text("chat.reply.advisories.none", locale, area);
        }
        StringBuilder sb = new StringBuilder(text("chat.reply.advisories.header", locale, area, items.size()));
        items.stream().limit(MAX_LINES).forEach(i -> sb.append("\n- ")
                .append(value(i, "title")).append(" – ").append(value(i, "regionName")));
        appendMore(sb, items.size(), locale);
        return sb.toString();
    }

    public String storms(Map<String, Object> data, String locale) {
        List<Map<String, Object>> storms = list(data.get("storms")).stream()
                .filter(s -> Boolean.TRUE.equals(s.get("active")))
                .toList();
        if (storms.isEmpty()) {
            return text("chat.reply.storms.none", locale);
        }
        StringBuilder sb = new StringBuilder(text("chat.reply.storms.header", locale, storms.size()));
        storms.stream().limit(MAX_LINES).forEach(s -> sb.append('\n').append(text("chat.reply.storms.line", locale,
                value(s, "name"), value(s, "maxWindKmh"), value(s, "nearestDistanceKm"),
                text(Boolean.TRUE.equals(s.get("affectsVietnam")) ? "chat.reply.storms.affects" : "chat.reply.storms.noAffect",
                        locale))));
        appendMore(sb, storms.size(), locale);
        return sb.toString();
    }

    /** provinceCode null = cả nước. */
    public String floods(Map<String, Object> data, String provinceCode, String place, String locale) {
        List<Map<String, Object>> stations = list(data.get("stations")).stream()
                .filter(s -> provinceCode == null || provinceCode.equals(s.get("provinceCode")))
                .toList();
        String area = provinceCode == null ? text("chat.reply.nationwide", locale) : place;
        if (stations.isEmpty()) {
            return text("chat.reply.floods.noStation", locale, area);
        }
        // Trạm đang cao hoặc sắp cao (đỉnh dự báo); trạm chưa có ngưỡng lũ (level null) không kết luận được.
        List<Map<String, Object>> high = stations.stream()
                .filter(s -> isHigh(s.get("level")) || isHigh(map(s.get("peak")).get("level")))
                .toList();
        long unknown = stations.stream().filter(s -> s.get("level") == null).count();
        StringBuilder sb = new StringBuilder(high.isEmpty()
                ? text("chat.reply.floods.none", locale, area, stations.size() - unknown)
                : text("chat.reply.floods.header", locale, area, high.size()));
        high.stream().limit(MAX_LINES).forEach(s -> sb.append('\n').append(text("chat.reply.floods.line", locale,
                value(s, "name"), value(s, "river"), value(map(s.get("today")), "discharge"),
                value(map(s.get("peak")), "date"))));
        appendMore(sb, high.size(), locale);
        if (unknown > 0) {
            sb.append('\n').append(text("chat.reply.floods.unknown", locale, unknown));
        }
        return sb.toString();
    }

    private boolean isHigh(Object level) {
        return level != null && !"NORMAL".equals(level);
    }

    private void appendMore(StringBuilder sb, int total, String locale) {
        if (total > MAX_LINES) {
            sb.append('\n').append(text("chat.reply.more", locale, total - MAX_LINES));
        }
    }

    private String value(Map<String, Object> map, String key) {
        return Objects.toString(map.get(key), "--");
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> list(Object value) {
        return value instanceof List<?> l ? (List<Map<String, Object>>) l : List.of();
    }
}
