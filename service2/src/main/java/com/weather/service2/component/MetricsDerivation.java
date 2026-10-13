package com.weather.service2.component;

import com.weather.service2.model.DailyMetrics;
import com.weather.service2.model.ThunderRisk;
import com.weather.service2.model.WeatherMetrics;
import com.weather.service2.util.AstronomyUtils;
import com.weather.service2.util.MeteoUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Function;

/**
 * Chỉ số tính thêm khi nạp dự báo / quan trắc (không gọi API): theo giờ (cloudBase, thunderRisk) và tổng hợp ngày từ số liệu
 * giờ của ngày địa phương 00:00-24:00 + Mặt Trăng. Giá trị null (thiếu số liệu) bị bỏ qua khi tổng hợp; không có giờ nào có số
 * liệu thì kết quả null.
 */
@Component
@RequiredArgsConstructor
public class MetricsDerivation {

    private final ThunderRiskRules thunderRules;

    /** Bổ sung cloudBase (m) và thunderRisk cho một mốc giờ. */
    public WeatherMetrics hourly(WeatherMetrics m) {
        if (m == null) {
            return null;
        }
        return m.toBuilder()
                .cloudBase(MeteoUtils.cloudBase(m.temp(), m.dewPoint()))
                .thunderRisk(thunderRules.evaluate(m))
                .build();
    }

    /**
     * Bổ sung vào chỉ số ngày của API: độ ẩm trung bình / thấp nhất / cao nhất, gió trung bình (trung bình giờ, không phải
     * gió lớn nhất), điểm sương trung bình, áp suất mực biển trung bình / thấp nhất, mây trung bình, tầm nhìn thấp nhất,
     * CAPE lớn nhất, nguy cơ dông cao nhất (từ {@code hours} đã qua {@link #hourly}) và Mặt Trăng lúc 12:00 của {@code date}.
     */
    public DailyMetrics daily(DailyMetrics api, LocalDate date, ZoneId zone, List<WeatherMetrics> hours) {
        List<WeatherMetrics> h = hours == null ? List.of() : hours.stream().filter(m -> m != null).toList();
        ThunderRisk thunder = null;
        for (WeatherMetrics m : h) {
            thunder = ThunderRisk.max(thunder, m.thunderRisk());
        }
        Instant noon = AstronomyUtils.representativeInstant(date, zone);
        DailyMetrics.DailyMetricsBuilder b = api == null ? DailyMetrics.builder() : api.toBuilder();
        return b.humidityAvg(MeteoUtils.round(mean(h, WeatherMetrics::humidity), 1))
                .humidityMin(min(h, WeatherMetrics::humidity))
                .humidityMax(max(h, WeatherMetrics::humidity))
                .windSpeedAvg(MeteoUtils.round(mean(h, WeatherMetrics::windSpeed), 2))
                .dewPointMean(MeteoUtils.round(mean(h, WeatherMetrics::dewPoint), 1))
                .pressureMean(MeteoUtils.round(mean(h, WeatherMetrics::pressure), 1))
                .pressureMin(min(h, WeatherMetrics::pressure))
                .cloudCoverMean(MeteoUtils.round(mean(h, WeatherMetrics::cloudCover), 1))
                .visibilityMin(min(h, WeatherMetrics::visibility))
                .capeMax(max(h, WeatherMetrics::cape))
                .thunderRisk(thunder)
                .moonPhase(MeteoUtils.round(AstronomyUtils.moonPhase(noon), 3))
                .moonIllumination(MeteoUtils.round(AstronomyUtils.moonIllumination(noon), 3))
                .moonPhaseKey(AstronomyUtils.moonPhaseKey(date, zone))
                .build();
    }

    private static Double mean(List<WeatherMetrics> hours, Function<WeatherMetrics, Double> field) {
        double sum = 0;
        int n = 0;
        for (WeatherMetrics m : hours) {
            Double v = field.apply(m);
            if (v != null) {
                sum += v;
                n++;
            }
        }
        return n == 0 ? null : sum / n;
    }

    private static Double min(List<WeatherMetrics> hours, Function<WeatherMetrics, Double> field) {
        Double best = null;
        for (WeatherMetrics m : hours) {
            Double v = field.apply(m);
            if (v != null && (best == null || v < best)) {
                best = v;
            }
        }
        return best;
    }

    private static Double max(List<WeatherMetrics> hours, Function<WeatherMetrics, Double> field) {
        Double best = null;
        for (WeatherMetrics m : hours) {
            Double v = field.apply(m);
            if (v != null && (best == null || v > best)) {
                best = v;
            }
        }
        return best;
    }
}
