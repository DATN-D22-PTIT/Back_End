package com.weather.service1.component;

import com.weather.service1.config.AppProperties;
import com.weather.service1.model.Advisory;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.AdvisoryType;
import com.weather.service1.model.CommuteOutlook;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.FloodOutlook;
import com.weather.service1.model.ForecastMetrics;
import com.weather.service1.model.ForecastPoint;
import com.weather.service1.model.MarineForecast;
import com.weather.service1.model.RiverDischarge;
import com.weather.service1.model.RiverStation;
import com.weather.service1.model.ThunderRisk;
import com.weather.service1.model.TropicalCyclone;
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
import java.util.Map;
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
            "35.0, , ",
            "35.1, HEAT, WARNING",
            "39.0, HEAT, WARNING"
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
        assertThat(result).containsExactly(new Advisory(AdvisoryType.HEAT, AdvisoryLevel.WARNING,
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
            "15.0, , ",
            "13.0, , ",
            "12.9, COLD_SEVERE, WARNING"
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
        assertThat(result).containsExactly(new Advisory(AdvisoryType.COLD_SEVERE, AdvisoryLevel.WARNING,
                at(TODAY, 0), at(TOMORROW, 0), 12.0, "°C"));
    }

    // ---------------------------------------------------------------- mưa lớn

    @ParameterizedTest
    @CsvSource({
            "10.0, , ",
            "10.1, WARNING, 50.1",
            "60.0, WARNING, 100.0",
            "60.1, DANGER, 100.1"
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
        // Cách nhau 23 giờ: một cửa sổ 24 giờ có 50,5 mm (trên 50 mm).
        assertThat(rules.evaluate(series((t, m) -> {
            if (t.equals(TODAY.atTime(12, 0))) {
                m.precip = 30.0;
            } else if (t.equals(TOMORROW.atTime(11, 0))) {
                m.precip = 20.5;
            }
        }), NOW)).containsExactly(new Advisory(AdvisoryType.HEAVY_RAIN, AdvisoryLevel.WARNING, at(TODAY, 11),
                at(TOMORROW, 11), 50.5, "mm"));
    }

    // ---------------------------------------------------------------- gió mạnh

    @ParameterizedTest
    @CsvSource({
            // Cấp Beaufort: km/h / 1,852 làm tròn hải lý/giờ; cấp 6 từ 22, cấp 8 từ 34 (Met Office). Gió giật không tính.
            "39.8, 80.0, , ",
            "39.9, 45.0, WARNING, 39.9",
            "62.0, 70.0, WARNING, 62.0",
            "62.1, 80.0, DANGER, 62.1"
    })
    void strongWindFollowsBeaufortForceOfSpeed(double speed, double gust, AdvisoryLevel level, Double peak) {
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

    // ---------------------------------------------------------------- sương mù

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
                .containsExactly(AdvisoryType.STRONG_WIND, AdvisoryType.HEAT, AdvisoryType.FOG);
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
                70.0, 2.8));
        assertThat(result.get(2).precipitationSum()).isZero();
        assertThat(result.get(0).date()).isEqualTo(TODAY);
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
                null, 0.6));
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
        assertThat(AdvisoryType.HEAT.titleKey(AdvisoryLevel.WARNING)).isEqualTo("advisory.heat.title");
    }

    // ---------------------------------------------------------------- biển động, bão, lũ

    @Test
    void roughSeaFromOffshoreWaves() {
        List<MarineForecast.Hour> hours = new ArrayList<>();
        for (int h = 0; h < 72; h++) {
            LocalDateTime t = TODAY.atStartOfDay().plusHours(h);
            double wave = t.toLocalDate().equals(TOMORROW) && t.getHour() >= 3 && t.getHour() <= 5
                    ? (t.getHour() == 4 ? 4.2 : 2.6) : 1.0;
            // Ngoài khung 48 giờ (ngày kia 12 giờ): bỏ qua.
            if (t.equals(TOMORROW.plusDays(1).atTime(12, 0))) {
                wave = 5.0;
            }
            hours.add(new MarineForecast.Hour(t.atZone(VN).toInstant(), wave, 90.0, 6.0, null, null, null, null, 28.0, 0.5,
                    10.0, 0.2));
        }
        assertThat(rules.roughSea(hours, NOW)).containsExactly(new Advisory(AdvisoryType.ROUGH_SEA, AdvisoryLevel.DANGER,
                at(TOMORROW, 3), at(TOMORROW, 6), 4.2, "m"));
        assertThat(rules.roughSea(hours.stream().map(h -> new MarineForecast.Hour(h.time(), Math.min(2.5, h.waveHeight()),
                null, null, null, null, null, null, null, null, null, null)).toList(), NOW)).isEmpty();
    }

    @Test
    void stormWarningAndDangerByForecastDistance() {
        Instant now = NOW;
        Instant pos = NOW.minus(Duration.ofHours(2));
        TropicalCyclone danger = storm(true, true, List.of(
                track(pos.minus(Duration.ofHours(6)), 900.0, false, List.of(), 100),
                track(pos, 650.0, false, List.of(), 110),
                track(pos.plus(Duration.ofHours(12)), 600.0, false, List.of(), 120),
                track(pos.plus(Duration.ofHours(24)), 350.0, true, List.of("48"), 135),
                track(pos.plus(Duration.ofHours(36)), 150.0, true, List.of("46", "48"), 125),
                track(pos.plus(Duration.ofHours(80)), 0.0, false, List.of("44"), 60)));
        Map<String, List<Advisory>> result = rules.storms(List.of(danger), now);
        Advisory expected = new Advisory(AdvisoryType.STORM, AdvisoryLevel.DANGER, pos.plus(Duration.ofHours(24)),
                pos.plus(Duration.ofHours(42)), 135.0, "km/h");
        // Điểm +80 giờ ngoài khung 72 giờ: tỉnh 44 không nhận cảnh báo.
        assertThat(result).containsOnlyKeys("46", "48");
        assertThat(result.get("46")).containsExactly(expected);

        // Gần nhất 180 km nhưng ngoài khung 48 giờ -> WARNING.
        TropicalCyclone warning = storm(true, true, List.of(
                track(pos, 700.0, false, List.of(), 90),
                track(pos.plus(Duration.ofHours(30)), 400.0, false, List.of("56"), 100),
                track(pos.plus(Duration.ofHours(60)), 180.0, false, List.of("56", "66"), 110)));
        assertThat(rules.storms(List.of(warning), now).get("66")).extracting(Advisory::level)
                .containsExactly(AdvisoryLevel.WARNING);
        // Không còn hoạt động / không ảnh hưởng -> không cảnh báo.
        assertThat(rules.storms(List.of(storm(false, false, danger.getTrack()), storm(true, false, danger.getTrack())), now))
                .isEmpty();
    }

    @Test
    void floodLevelsFromStationThresholds() {
        RiverStation.Thresholds t = new RiverStation.Thresholds(500.0, 1000.0, 2000.0, null, null, null, null);
        List<RiverDischarge.Day> days = new ArrayList<>();
        double[] values = {3000, 900, 1200, 2500, 1100, 500, 1500, 400, 5000};
        for (int i = 0; i < values.length; i++) {
            // Ngày hôm qua (3000) và ngày thứ 8 trở đi (5000) nằm ngoài khung 7 ngày.
            days.add(new RiverDischarge.Day(TODAY.plusDays(i - 1L).toString(), values[i], null, null));
        }
        Map<String, List<Advisory>> result = rules.floods(List.of(
                new FloodOutlook("a", "01", t, days),
                new FloodOutlook("b", "01", null, days),
                new FloodOutlook("c", "15", t, List.of(new RiverDischarge.Day(TODAY.toString(), 900.0, null, null)))), NOW);
        assertThat(result).containsOnlyKeys("01");
        assertThat(result.get("01")).containsExactly(
                new Advisory(AdvisoryType.FLOOD, AdvisoryLevel.DANGER, at(TOMORROW, 0), at(TODAY.plusDays(4), 0), 2500.0, "m³/s"),
                new Advisory(AdvisoryType.FLOOD, AdvisoryLevel.WARNING, at(TODAY.plusDays(5), 0), at(TODAY.plusDays(6), 0), 1500.0,
                        "m³/s"));
    }

    private static TropicalCyclone storm(boolean active, boolean affects, List<TropicalCyclone.TrackPoint> track) {
        TropicalCyclone.TrackPoint position = track.stream().filter(p -> !p.forecast()).reduce((a, b) -> b).orElseThrow();
        return TropicalCyclone.builder().id("x").active(active).affectsVietnam(affects).position(position).track(track).build();
    }

    /** Điểm đường đi; forecast = sau thời điểm hiện tại. */
    private static TropicalCyclone.TrackPoint track(Instant time, double distanceKm, boolean inEastSea, List<String> regions,
                                                    double wind) {
        return new TropicalCyclone.TrackPoint(time, 16.0, 110.0, wind, time.isAfter(NOW), distanceKm,
                inEastSea, regions);
    }

    // ---------------------------------------------------------------- dữ liệu thử

    private static List<ForecastPoint> humid(int hours, double humidity, double temp, double dew) {
        return series((t, m) -> {
            if (t.toLocalDate().equals(TOMORROW) && t.getHour() >= 1 && t.getHour() < 1 + hours) {
                m.humidity = humidity;
                m.temp = temp;
                m.dew = dew;
            }
        });
    }

    private static List<ForecastPoint> fog(double visibility) {
        return series((t, m) -> {
            if (t.equals(TOMORROW.atTime(5, 0))) {
                m.vis = visibility;
            }
        });
    }

    /** 72 giờ từ 00:00 hôm nay (giờ VN), chỉ số nền không vượt ngưỡng nào; {@code tweak} sửa theo giờ địa phương. */
    private static List<ForecastPoint> series(BiConsumer<LocalDateTime, M> tweak) {
        List<ForecastPoint> out = new ArrayList<>();
        Instant issuedAt = TODAY.atTime(10, 0).atZone(VN).toInstant();
        LocalDateTime t = TODAY.atStartOfDay();
        for (int h = 0; h < 72; h++, t = t.plusHours(1)) {
            M m = new M();
            tweak.accept(t, m);
            out.add(ForecastPoint.builder().regionCode("01").forecastTime(t.atZone(VN).toInstant()).issuedAt(issuedAt)
                    .metrics(m.build()).build());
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
        Double cape = null;
        Double snowfall = null;
        ThunderRisk risk = null;
        Boolean isDay = null;
        int code = 1;

        ForecastMetrics build() {
            return new ForecastMetrics(temp, temp + 2, humidity, dew, wind, gust, precip, prob, vis, code, cape, snowfall, risk, isDay);
        }
    }
}
