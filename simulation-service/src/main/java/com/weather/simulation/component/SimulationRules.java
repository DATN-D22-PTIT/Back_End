package com.weather.simulation.component;

import com.weather.commons.exception.AppException;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Kiểm tra dữ liệu kịch bản theo cấu hình app.simulation: tham số (khóa và khoảng của GET /simulation/params), khoảng thời gian
 * (GET /simulation/limits), số tỉnh. Lỗi -> {@link AppException} 400 với khóa i18n.
 */
@Component
@RequiredArgsConstructor
public class SimulationRules {

    private final AppProperties props;

    /** Khoảng mô phỏng đã chuẩn hóa: start làm tròn xuống đầu giờ, end = start + hours. */
    public record Period(Instant start, Instant end, int hours) {
    }

    /**
     * Chuẩn hóa và kiểm tra khoảng mô phỏng: 1 ≤ hours ≤ maxHours, start ≥ (đầu giờ hiện tại − maxPastDays ngày),
     * end ≤ hiện tại + maxFutureDays ngày.
     */
    public Period period(Instant start, Integer hours) {
        AppProperties.Limits limits = props.getSimulation().getLimits();
        if (start == null) {
            throw AppException.badRequest(MessageKeys.PERIOD_REQUIRED);
        }
        if (hours == null || hours < 1 || hours > limits.getMaxHours()) {
            throw AppException.badRequest(MessageKeys.PERIOD_HOURS_INVALID, limits.getMaxHours());
        }
        Instant now = Instant.now();
        Instant s = TimeUtils.hourFloor(start);
        Instant earliest = TimeUtils.hourFloor(now).minus(Duration.ofDays(limits.getMaxPastDays()));
        if (s.isBefore(earliest)) {
            throw AppException.badRequest(MessageKeys.PERIOD_START_TOO_EARLY, limits.getMaxPastDays());
        }
        Instant end = TimeUtils.plusHours(s, hours);
        Instant latest = now.plus(Duration.ofDays(limits.getMaxFutureDays()));
        if (end.isAfter(latest)) {
            throw AppException.badRequest(MessageKeys.PERIOD_END_TOO_LATE, limits.getMaxFutureDays());
        }
        return new Period(s, end, hours);
    }

    /**
     * Kiểm tra tham số điều chỉnh: khóa phải có trong app.simulation.params, giá trị trong [min, max]; giá trị null bị bỏ.
     *
     * @return bản sao chỉ gồm giá trị khác null (thứ tự theo cấu hình)
     */
    public Map<String, Double> params(Map<String, Double> adjusted) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (adjusted == null || adjusted.isEmpty()) {
            return out;
        }
        for (Map.Entry<String, Double> e : adjusted.entrySet()) {
            AppProperties.Param p = param(e.getKey())
                    .orElseThrow(() -> AppException.badRequest(MessageKeys.PARAM_UNKNOWN, e.getKey()));
            Double v = e.getValue();
            if (v == null) {
                continue;
            }
            if (v.isNaN() || v.isInfinite() || v < p.getMin() || v > p.getMax()) {
                throw AppException.badRequest(MessageKeys.PARAM_OUT_OF_RANGE, p.getKey(), p.getMin(), p.getMax());
            }
        }
        for (AppProperties.Param p : props.getSimulation().getParams()) {
            Double v = adjusted.get(p.getKey());
            if (v != null) {
                out.put(p.getKey(), v);
            }
        }
        return out;
    }

    /** Đủ mọi khóa tham số: giá trị đã chọn hoặc defaultValue (gửi ai-engine làm adjustments.global). */
    public Map<String, Double> withDefaults(Map<String, Double> adjusted) {
        Map<String, Double> out = new LinkedHashMap<>();
        for (AppProperties.Param p : props.getSimulation().getParams()) {
            Double v = adjusted == null ? null : adjusted.get(p.getKey());
            out.put(p.getKey(), v != null ? v : p.getDefaultValue());
        }
        return out;
    }

    /** Kiểm tra số tỉnh: không rỗng, không vượt maxRegions. */
    public void checkRegionCount(List<String> regionCodes) {
        if (regionCodes == null || regionCodes.isEmpty()) {
            throw AppException.badRequest(MessageKeys.REGIONS_REQUIRED);
        }
        int max = props.getSimulation().getLimits().getMaxRegions();
        if (regionCodes.size() > max) {
            throw AppException.badRequest(MessageKeys.REGIONS_TOO_MANY, max);
        }
    }

    private Optional<AppProperties.Param> param(String key) {
        return props.getSimulation().getParams().stream().filter(p -> p.getKey().equals(key)).findFirst();
    }
}
