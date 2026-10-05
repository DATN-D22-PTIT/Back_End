package com.weather.service1.component;

import com.weather.service1.config.AppProperties;
import com.weather.service1.model.Advisory;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.AdvisoryType;
import com.weather.service1.model.CommuteOutlook;
import com.weather.service1.model.CommuteVerdict;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.ForecastMetrics;
import com.weather.service1.model.HourlyForecast;
import com.weather.service1.util.CommuteWindowUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Luật cảnh báo thuần (không Spring): ngưỡng mặc định của AppProperties, "now" = 10:20 giờ VN ngày 10/01/2026. */
class AdvisoryRulesTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final LocalDate TODAY = LocalDate.of(2026, 1, 10);
    private static final LocalDate TOMORROW = TODAY.plusDays(1);
    private static final Instant NOW = TODAY.atTime(10, 20).atZone(VN).toInstant();
    private static final List<CommuteWindow> DEFAULT_WINDOWS = List.of(new CommuteWindow("07:00", "09:00"),
            new CommuteWindow("17:00", "19:00"));

    private final AdvisoryRules rules = new AdvisoryRules(new AppProperties());

    // ---------------------------------------------------------------- nắng nóng

    @ParameterizedTest
    @CsvSource({
            "34.9, , ",
            "35.0, HEAT, WARNING",
            "36.9, HEAT, WARNING",
            "37.0, HEAT_SEVERE, WARNING",
            "38.9, HEAT_SEVERE, WARNING",
            "39.0, HEAT_EXTREME, DANGER"
    })
    void heatFollowsDailyMaximum(double max, AdvisoryType type, AdvisoryLevel level) {
        List<Advisory> result = rules.evaluate(series((t, m) -> {
            if (t.toLocalDate().equals(TOMORROW) && t.getHour() == 13) {
                m.temp = max;
            }
        }), NOW);
        if (type == null) {
            assertThat(result).isEmpty();
            return;
        }
        assertThat(result).containsExactly(new Advisory(type, level, at(TOMORROW, 13), at(TOMORROW, 14), max, "°C"));
    }

    @Test
    void heatOnConsecutiveDaysIsOneEventWithTheHighestPeak() {
        List<Advisory> result = rules.evaluate(series((t, m) -> {
            if (t.getHour() >= 13 && t.getHour() <= 15) {
                m.temp = t.toLocalDate().equals(TODAY) ? 36.0 : t.toLocalDate().equals(TOMORROW) ? 38.0 : 28.0;
            }
        }), NOW);
        assertThat(result).containsExactly(new Advisory(AdvisoryType.HEAT_SEVERE, AdvisoryLevel.WARNING,
                at(TODAY, 13), at(TOMORROW, 16), 38.0, "°C"));
    }

    @Test
    void heatThatAlreadyEndedIsNotActive() {
        // 08:00 hôm nay đã qua (now 10:20): ngày vẫn có Tmax 36 nhưng cảnh báo kết thúc lúc 09:00.
        assertThat(rules.evaluate(series((t, m) -> {
            if (t.toLocalDate().equals(TODAY) && t.getHour() == 8) {
                m.temp = 36.0;
            }
        }), NOW)).isEmpty();
    }

    // ---------------------------------------------------------------- rét

    @ParameterizedTest
    @CsvSource({
            "15.1, , ",
            "15.0, COLD, WARNING",
            "13.1, COLD, WARNING",
            "13.0, COLD_SEVERE, DANGER"
    })
    void coldFollowsDailyMean(double mean, AdvisoryType type, AdvisoryLevel level) {
        // Trung bình ngày = mean: nửa ngày mean - 1, nửa ngày mean + 1.
        List<Advisory> result = rules.evaluate(series((t, m) -> {
            if (t.toLocalDate().equals(TOMORROW)) {
                m.temp = t.getHour() % 2 == 0 ? mean - 1 : mean + 1;
                m.dew = m.temp - 5;
            }
        }), NOW);
        if (type == null) {
            assertThat(result).isEmpty();
            return;
        }
        assertThat(result).containsExactly(new Advisory(type, level, at(TOMORROW, 0), at(TOMORROW.plusDays(1), 0), mean, "°C"));
    }

    @Test
    void coldTodayCountsPastHoursAndPartialDayIsSkipped() {
        List<Advisory> result = rules.evaluate(series((t, m) -> {
            // Hôm nay cả ngày 12 °C (kể cả các giờ đã qua); ngày kia cũng lạnh nhưng chỉ 10 giờ nằm trong khung 48 giờ.
            if (!t.toLocalDate().equals(TOMORROW)) {
                m.temp = 12.0;
                m.dew = 6.0;
            }
        }), NOW);
        assertThat(result).containsExactly(new Advisory(AdvisoryType.COLD_SEVERE, AdvisoryLevel.DANGER,
                at(TODAY, 0), at(TOMORROW, 0), 12.0, "°C"));
    }

    // ---------------------------------------------------------------- mưa lớn

    @ParameterizedTest
    @CsvSource({
            "9.9, , ",
            "10.0, WARNING, 50.0",
            "59.9, WARNING, 99.9",
            "60.0, DANGER, 100.0"
    })
    void heavyRainFollowsRolling24hSum(double third, AdvisoryLevel level, Double peak) {
        List<Advisory> result = rules.evaluate(series((t, m) -> {
            if (t.toLocalDate().equals(TOMORROW) && t.getHour() >= 13 && t.getHour() <= 15) {
                m.precip = t.getHour() == 15 ? third : 20.0;
            }
        }), NOW);
        if (level == null) {
            assertThat(result).isEmpty();
            return;
        }
        // Lượng mưa tại mốc T là của giờ (T−1h, T]: mưa từ 12:00 tới 15:00.
        assertThat(result).containsExactly(new Advisory(AdvisoryType.HEAVY_RAIN, level, at(TOMORROW, 12), at(TOMORROW, 15),
                peak, "mm"));
    }

    @Test
    void heavyRainOnlyCountsRainWithin24Hours() {
        // Cách nhau 25 giờ: không cửa sổ 24 giờ nào đủ 50 mm.
        assertThat(rules.evaluate(series((t, m) -> {
            if (t.equals(TODAY.atTime(12, 0)) || t.equals(TOMORROW.atTime(13, 0))) {
                m.precip = 30.0;
            }
        }), NOW)).isEmpty();
        // Cách nhau 23 giờ: một cửa sổ 24 giờ có 50 mm.
        assertThat(rules.evaluate(series((t, m) -> {
            if (t.equals(TODAY.atTime(12, 0))) {
                m.precip = 30.0;
            } else if (t.equals(TOMORROW.atTime(11, 0))) {
                m.precip = 20.0;
            }
        }), NOW)).containsExactly(new Advisory(AdvisoryType.HEAVY_RAIN, AdvisoryLevel.WARNING, at(TODAY, 11),
                at(TOMORROW, 11), 50.0, "mm"));
    }

    // ---------------------------------------------------------------- gió mạnh

    @ParameterizedTest
    @CsvSource({
            "38.9, 49.9, , ",
            "39.0, 45.0, WARNING, 45.0",
            "30.0, 50.0, WARNING, 50.0",
            "61.9, 70.0, WARNING, 70.0",
            "62.0, 80.0, DANGER, 80.0"
    })
    void strongWindFollowsSpeedOrGusts(double speed, double gust, AdvisoryLevel level, Double peak) {
        List<Advisory> result = rules.evaluate(series((t, m) -> {
            if (t.equals(TOMORROW.atTime(9, 0))) {
                m.wind = speed;
                m.gust = gust;
            }
        }), NOW);
        if (level == null) {
            assertThat(result).isEmpty();
            return;
        }
        assertThat(result).containsExactly(new Advisory(AdvisoryType.STRONG_WIND, level, at(TOMORROW, 9), at(TOMORROW, 10),
                peak, "km/h"));
    }

    // ---------------------------------------------------------------- nồm ẩm, sương mù

    @Test
    void humidNeedsThreeConsecutiveHoursNearDewPoint() {
        assertThat(rules.evaluate(humid(3, 90.0, 21.3, 19.8), NOW)).containsExactly(new Advisory(AdvisoryType.HUMID,
                AdvisoryLevel.INFO, at(TOMORROW, 1), at(TOMORROW, 4), 90.0, "%"));
        assertThat(rules.evaluate(humid(2, 95.0, 20.0, 19.0), NOW)).isEmpty();
        assertThat(rules.evaluate(humid(3, 89.9, 20.0, 19.0), NOW)).isEmpty();
        assertThat(rules.evaluate(humid(3, 95.0, 20.0, 18.4), NOW)).isEmpty();
    }

    @Test
    void humidOnlyInTheNorthDuringNomSeason() {
        // Cùng chuỗi độ ẩm: TP. Hồ Chí Minh không có nồm ẩm.
        List<HourlyForecast> south = humid(3, 95.0, 20.0, 19.0).stream().map(f -> f.toBuilder().regionCode("79").build()).toList();
        assertThat(rules.evaluate(south, NOW)).isEmpty();
        // Hà Nội tháng 10 (ngoài mùa nồm): không cảnh báo.
        Duration shift = Duration.ofDays(270);
        List<HourlyForecast> october = humid(3, 95.0, 20.0, 19.0).stream()
                .map(f -> f.toBuilder().forecastTime(f.getForecastTime().plus(shift)).build()).toList();
        assertThat(rules.evaluate(october, NOW.plus(shift))).isEmpty();
    }

    @Test
    void fogBelowOneKilometre() {
        assertThat(rules.evaluate(fog(999.0), NOW)).containsExactly(new Advisory(AdvisoryType.FOG, AdvisoryLevel.INFO,
                at(TOMORROW, 5), at(TOMORROW, 6), 999.0, "m"));
        assertThat(rules.evaluate(fog(1000.0), NOW)).isEmpty();
    }

    @Test
    void advisoriesAreSortedByLevelThenStart() {
        List<Advisory> result = rules.evaluate(series((t, m) -> {
            if (t.equals(TOMORROW.atTime(5, 0))) {
                m.vis = 500.0;
            }
            if (t.equals(TOMORROW.atTime(9, 0))) {
                m.wind = 45.0;
            }
            if (t.equals(TOMORROW.atTime(14, 0))) {
                m.temp = 39.5;
            }
        }), NOW);
        assertThat(result).extracting(Advisory::type)
                .containsExactly(AdvisoryType.HEAT_EXTREME, AdvisoryType.STRONG_WIND, AdvisoryType.FOG);
    }

    // ---------------------------------------------------------------- mưa giờ đi làm

    @Test
    void commuteSkipsEndedWindowsAndUsesHoursInsideTheWindow() {
        List<CommuteOutlook> result = rules.commute(series((t, m) -> {
            if (t.equals(TOMORROW.atTime(7, 0)) || t.equals(TOMORROW.atTime(10, 0))) {
                // Mốc 07:00 là mưa của 06:00–07:00, mốc 10:00 là của 09:00–10:00: nằm ngoài khung 07:00–09:00.
                m.prob = 90.0;
                m.precip = 5.0;
            }
            if (t.equals(TOMORROW.atTime(8, 0))) {
                m.prob = 70.0;
                m.precip = 1.2;
            }
            if (t.equals(TOMORROW.atTime(9, 0))) {
                m.prob = 40.0;
                m.precip = 1.6;
            }
        }), DEFAULT_WINDOWS, NOW);
        // 07:00–09:00 hôm nay đã qua lúc 10:20.
        assertThat(result).extracting(CommuteOutlook::day, CommuteOutlook::start)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(CommuteOutlook.Day.TODAY, "17:00"),
                        org.assertj.core.groups.Tuple.tuple(CommuteOutlook.Day.TOMORROW, "07:00"),
                        org.assertj.core.groups.Tuple.tuple(CommuteOutlook.Day.TOMORROW, "17:00"));
        assertThat(result.get(1)).isEqualTo(new CommuteOutlook(CommuteOutlook.Day.TOMORROW, TOMORROW, "07:00", "09:00",
                70.0, 2.8, CommuteVerdict.RAIN));
        assertThat(result.get(2).verdict()).isEqualTo(CommuteVerdict.DRY);
        assertThat(result.get(0).date()).isEqualTo(TODAY);
    }

    @ParameterizedTest
    @CsvSource({
            "29, 0.1, 0.0, DRY",
            "29, 0.1, 0.1, MAYBE",
            "30, 0.0, 0.0, MAYBE",
            "59, 0.0, 0.0, MAYBE",
            "60, 0.0, 0.0, RAIN"
    })
    void commuteVerdictThresholds(double probability, double rain8, double rain9, CommuteVerdict verdict) {
        List<CommuteOutlook> result = rules.commute(series((t, m) -> {
            if (t.equals(TOMORROW.atTime(8, 0))) {
                m.prob = probability;
                m.precip = rain8;
            }
            if (t.equals(TOMORROW.atTime(9, 0))) {
                m.prob = 0.0;
                m.precip = rain9;
            }
        }), List.of(new CommuteWindow("07:00", "09:00")), NOW);
        assertThat(result).hasSize(1);
        assertThat(result.get(0).maxPrecipitationProbability()).isEqualTo(probability);
        assertThat(result.get(0).verdict()).isEqualTo(verdict);
    }

    @Test
    void commuteWindowInProgressIgnoresPastHoursAndMissingProbability() {
        List<CommuteOutlook> result = rules.commute(series((t, m) -> {
            if (t.equals(TODAY.atTime(10, 0))) {
                // Giờ 09:00–10:00 đã qua.
                m.prob = 95.0;
                m.precip = 8.0;
            }
            if (t.toLocalDate().equals(TODAY) && t.getHour() >= 11 && t.getHour() <= 12) {
                m.prob = null;
                m.precip = 0.3;
            }
        }), List.of(new CommuteWindow("10:00", "12:00")), NOW);
        assertThat(result.get(0)).isEqualTo(new CommuteOutlook(CommuteOutlook.Day.TODAY, TODAY, "10:00", "12:00",
                null, 0.6, CommuteVerdict.MAYBE));
    }

    @Test
    void commuteWindowParsing() {
        assertThat(CommuteWindowUtils.parse("07:00-09:00, 17:30 - 19:00")).containsExactly(
                new CommuteWindow("07:00", "09:00"), new CommuteWindow("17:30", "19:00"));
        assertThat(CommuteWindowUtils.isValid(new CommuteWindow("07:00", "09:00"))).isTrue();
        assertThat(CommuteWindowUtils.isValid(new CommuteWindow("09:00", "07:00"))).isFalse();
        assertThat(CommuteWindowUtils.isValid(new CommuteWindow("7:00", "09:00"))).isFalse();
        assertThat(CommuteWindowUtils.isValid(new CommuteWindow("23:00", "24:00"))).isFalse();
        assertThatThrownBy(() -> CommuteWindowUtils.parse("07:00")).isInstanceOf(IllegalArgumentException.class);
        assertThat(AdvisoryType.HEAVY_RAIN.titleKey(AdvisoryLevel.DANGER)).isEqualTo("advisory.heavyRain.danger.title");
        assertThat(AdvisoryType.HEAVY_RAIN.titleKey(AdvisoryLevel.WARNING)).isEqualTo("advisory.heavyRain.title");
        assertThat(AdvisoryType.HEAT_EXTREME.titleKey(AdvisoryLevel.DANGER)).isEqualTo("advisory.heatExtreme.title");
    }

    // ---------------------------------------------------------------- dữ liệu thử

    private static List<HourlyForecast> humid(int hours, double humidity, double temp, double dew) {
        return series((t, m) -> {
            if (t.toLocalDate().equals(TOMORROW) && t.getHour() >= 1 && t.getHour() < 1 + hours) {
                m.humidity = humidity;
                m.temp = temp;
                m.dew = dew;
            }
        });
    }

    private static List<HourlyForecast> fog(double visibility) {
        return series((t, m) -> {
            if (t.equals(TOMORROW.atTime(5, 0))) {
                m.vis = visibility;
            }
        });
    }

    /** 72 giờ từ 00:00 hôm nay (giờ VN), chỉ số nền không vượt ngưỡng nào; {@code tweak} sửa theo giờ địa phương. */
    private static List<HourlyForecast> series(BiConsumer<LocalDateTime, M> tweak) {
        List<HourlyForecast> out = new ArrayList<>();
        Instant issuedAt = TODAY.atTime(10, 0).atZone(VN).toInstant();
        LocalDateTime t = TODAY.atStartOfDay();
        for (int h = 0; h < 72; h++, t = t.plusHours(1)) {
            M m = new M();
            tweak.accept(t, m);
            out.add(HourlyForecast.builder().regionCode("01").forecastTime(t.atZone(VN).toInstant()).issuedAt(issuedAt)
                    .metrics(m.build()).sourceType(HourlyForecast.SOURCE_EXTERNAL_API).sourceCode("OPEN_METEO").build());
        }
        return out;
    }

    private static Instant at(LocalDate date, int hour) {
        return date.atTime(hour, 0).atZone(VN).toInstant();
    }

    /** Chỉ số nền của một giờ: 28 °C, độ ẩm 70 %, điểm sương 20 °C, gió 10 km/h, giật 20 km/h, khô, tầm nhìn 20 km. */
    private static final class M {
        double temp = 28.0;
        double humidity = 70.0;
        double dew = 20.0;
        double wind = 10.0;
        double gust = 20.0;
        double precip = 0.0;
        Double prob = 10.0;
        double vis = 20_000.0;

        ForecastMetrics build() {
            return new ForecastMetrics(temp, temp + 2, humidity, dew, wind, gust, precip, prob, vis, 1);
        }
    }
}
