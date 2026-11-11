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

    /** Ngưỡng tính một giờ là "có mưa" (mm), như precipitation_hours của Open-Meteo. */
    private static final double PRECIP_HOUR_MM = 0.1;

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

    /**
     * Chỉ số ngày dựng hoàn toàn từ quan trắc giờ (lịch sử thời tiết, không có daily của API): nhiệt độ / cảm giác cao nhất,
     * thấp nhất, trung bình; tổng mưa / mưa diện rộng / mưa rào / tuyết; số giờ có mưa (≥ {@value #PRECIP_HOUR_MM} mm);
     * gió / gió giật lớn nhất; tổng bức xạ (W/m² mỗi giờ -> MJ/m²); tổng ET0; trạng thái đại diện {@code weatherCode} (truyền
     * vào). Phần còn lại (độ ẩm, áp suất, mây, Mặt Trăng...) như {@link #daily}. Không có xác suất mưa, UV, mặt trời mọc / lặn.
     */
    public DailyMetrics observedDaily(LocalDate date, ZoneId zone, List<WeatherMetrics> hours, Integer weatherCode) {
        List<WeatherMetrics> h = hours == null ? List.of() : hours.stream().filter(m -> m != null).toList();
        Double radiation = sum(h, WeatherMetrics::shortwaveRadiation);
        long wetHours = h.stream().filter(m -> m.precipitation() != null && m.precipitation() >= PRECIP_HOUR_MM).count();
        DailyMetrics observed = DailyMetrics.builder()
                .tempMax(max(h, WeatherMetrics::temp))
                .tempMin(min(h, WeatherMetrics::temp))
                .tempMean(MeteoUtils.round(mean(h, WeatherMetrics::temp), 1))
                .feelsLikeMax(max(h, WeatherMetrics::feelsLike))
                .feelsLikeMin(min(h, WeatherMetrics::feelsLike))
                .precipitationSum(MeteoUtils.round(sum(h, WeatherMetrics::precipitation), 2))
                .rainSum(MeteoUtils.round(sum(h, WeatherMetrics::rain), 2))
                .showersSum(MeteoUtils.round(sum(h, WeatherMetrics::showers), 2))
                .snowfallSum(MeteoUtils.round(sum(h, WeatherMetrics::snowfall), 2))
                .precipitationHours(h.stream().anyMatch(m -> m.precipitation() != null) ? (double) wetHours : null)
                .windSpeedMax(max(h, WeatherMetrics::windSpeed))
                .windGustsMax(max(h, WeatherMetrics::windGusts))
                .shortwaveRadiationSum(radiation == null ? null : MeteoUtils.round(radiation * 3600 / 1_000_000, 2))
                .et0Sum(MeteoUtils.round(sum(h, WeatherMetrics::et0), 2))
                .weatherCode(weatherCode)
                .build();
        return daily(observed, date, zone, h);
    }

    private static Double sum(List<WeatherMetrics> hours, Function<WeatherMetrics, Double> field) {
        double total = 0;
        boolean any = false;
        for (WeatherMetrics m : hours) {
            Double v = field.apply(m);
            if (v != null) {
                total += v;
                any = true;
            }
        }
        return any ? total : null;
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
