package com.weather.service2.component;

import com.weather.commons.i18n.Messages;
import com.weather.service2.dto.response.ConditionRef;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Ánh xạ mã thời tiết WMO (Open-Meteo weather_code) sang nhóm trạng thái + mô tả i18n + icon.
 * Mô tả lấy từ khóa forecast.condition.&lt;nhóm&gt; nên dịch theo Accept-Language.
 */
@Component
@RequiredArgsConstructor
public class ConditionCatalog {

    /** Mã WMO -> nhóm (tên camelCase dùng luôn cho khóa i18n). */
    private static final Map<Integer, String> GROUPS = Map.ofEntries(
            Map.entry(0, "clear"),
            Map.entry(1, "mainlyClear"),
            Map.entry(2, "partlyCloudy"),
            Map.entry(3, "overcast"),
            Map.entry(45, "fog"), Map.entry(48, "fog"),
            Map.entry(51, "drizzle"), Map.entry(53, "drizzle"), Map.entry(55, "drizzle"),
            Map.entry(56, "drizzle"), Map.entry(57, "drizzle"),
            Map.entry(61, "rain"), Map.entry(63, "rain"), Map.entry(65, "rain"),
            Map.entry(66, "rain"), Map.entry(67, "rain"),
            Map.entry(80, "rain"), Map.entry(81, "rain"), Map.entry(82, "rain"),
            Map.entry(71, "snow"), Map.entry(73, "snow"), Map.entry(75, "snow"),
            Map.entry(77, "snow"), Map.entry(85, "snow"), Map.entry(86, "snow"),
            Map.entry(95, "thunderstorm"), Map.entry(96, "thunderstorm"), Map.entry(99, "thunderstorm"));

    private final Messages messages;

    public ConditionRef resolve(Integer weatherCode) {
        String group = weatherCode == null ? "unknown" : GROUPS.getOrDefault(weatherCode, "unknown");
        String code = group.replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase();
        return new ConditionRef(code, messages.get("forecast.condition." + group), group);
    }

    /** Mức độ nghiêm trọng để hòa trạng thái trong ngày (mưa > mây > nắng). */
    public int severity(Integer weatherCode) {
        String group = weatherCode == null ? "unknown" : GROUPS.getOrDefault(weatherCode, "unknown");
        return switch (group) {
            case "thunderstorm", "snow" -> 5;
            case "rain" -> 4;
            case "drizzle" -> 3;
            case "fog", "overcast" -> 2;
            case "partlyCloudy", "mainlyClear" -> 1;
            default -> 0;
        };
    }
}
