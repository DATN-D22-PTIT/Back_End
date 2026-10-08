package com.weather.service1.component;

import com.weather.service1.config.AppProperties;
import com.weather.service1.model.Advisory;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.AdvisoryType;
import com.weather.service1.model.CommuteOutlook;
import com.weather.service1.model.CommuteVerdict;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.FloodOutlook;
import com.weather.service1.model.ForecastMetrics;
import com.weather.service1.model.ForecastPoint;
import com.weather.service1.model.MarineForecast;
import com.weather.service1.model.RiverDischarge;
import com.weather.service1.model.RiverStation;
import com.weather.service1.model.StormCategory;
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
        List<ForecastPoint> south = humid(3, 95.0, 20.0, 19.0).stream().map(f -> f.toBuilder().regionCode("79").build()).toList();
        assertThat(rules.evaluate(south, NOW)).isEmpty();
        // Hà Nội tháng 10 (ngoài mùa nồm): không cảnh báo.
        Duration shift = Duration.ofDays(270);
        List<ForecastPoint> october = humid(3, 95.0, 20.0, 19.0).stream()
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

    // ---------------------------------------------------------------- dông sét, sương muối

    @Test
    void thunderstormFollowsServiceRisk() {
        // HIGH không cảnh báo; VERY_HIGH 14-15h -> WARNING (CAPE 3800 < 4000), đỉnh CAPE lớn nhất của các giờ nguy cơ.
        List<Advisory> result = rules.evaluate(series((t, m) -> {
            if (t.toLocalDate().equals(TOMORROW) && t.getHour() >= 13 && t.getHour() <= 16) {
                m.risk = t.getHour() == 14 || t.getHour() == 15 ? ThunderRisk.VERY_HIGH : ThunderRisk.HIGH;
                m.cape = t.getHour() == 15 ? 3800.0 : 2600.0;
            }
            if (t.toLocalDate().equals(TOMORROW) && t.getHour() == 20) {
                m.risk = ThunderRisk.MODERATE;
                m.cape = 1200.0;
            }
        }), NOW);
        assertThat(result).containsExactly(new Advisory(AdvisoryType.THUNDERSTORM, AdvisoryLevel.WARNING, at(TOMORROW, 14),
                at(TOMORROW, 16), 3800.0, "J/kg"));
        // Chỉ HIGH -> không có cảnh báo.
        assertThat(rules.evaluate(series((t, m) -> {
            if (t.equals(TOMORROW.atTime(9, 0))) {
                m.risk = ThunderRisk.HIGH;
                m.cape = 3000.0;
            }
        }), NOW)).isEmpty();
        // VERY_HIGH + CAPE >= 4000 -> DANGER; VERY_HIGH + mưa đá (mã 96) dù CAPE thấp -> DANGER; thiếu CAPE -> đỉnh 0.
        assertThat(rules.evaluate(series((t, m) -> {
            if (t.equals(TOMORROW.atTime(15, 0))) {
                m.risk = ThunderRisk.VERY_HIGH;
                m.cape = 4200.0;
            }
        }), NOW)).containsExactly(new Advisory(AdvisoryType.THUNDERSTORM, AdvisoryLevel.DANGER, at(TOMORROW, 15),
                at(TOMORROW, 16), 4200.0, "J/kg"));
        assertThat(rules.evaluate(series((t, m) -> {
            if (t.equals(TOMORROW.atTime(9, 0))) {
                m.risk = ThunderRisk.VERY_HIGH;
                m.code = 96;
            }
        }), NOW)).containsExactly(new Advisory(AdvisoryType.THUNDERSTORM, AdvisoryLevel.DANGER, at(TOMORROW, 9),
                at(TOMORROW, 10), 0.0, "J/kg"));
        assertThat(AdvisoryType.THUNDERSTORM.titleKey(AdvisoryLevel.DANGER)).isEqualTo("advisory.thunderstorm.danger.title");
    }

    @Test
    void thunderstormMergesSeparateBurstsOfTheSameDay() {
        // Hai đợt VERY_HIGH cùng ngày (13-14h và 19h) -> một mục 13:00-20:00; đợt ngày kia tách mục riêng.
        List<Advisory> result = rules.evaluate(series((t, m) -> {
            boolean burst = t.toLocalDate().equals(TOMORROW) && (t.getHour() == 13 || t.getHour() == 14 || t.getHour() == 19);
            if (burst) {
                m.risk = ThunderRisk.VERY_HIGH;
                m.cape = t.getHour() == 19 ? 2600.0 : 1800.0;
            }
            if (t.toLocalDate().equals(TOMORROW.plusDays(1)) && t.getHour() == 2) {
                m.risk = ThunderRisk.VERY_HIGH;
                m.cape = 1500.0;
            }
        }), NOW);
        assertThat(result).containsExactly(
                new Advisory(AdvisoryType.THUNDERSTORM, AdvisoryLevel.WARNING, at(TOMORROW, 13), at(TOMORROW, 20), 2600.0, "J/kg"),
                new Advisory(AdvisoryType.THUNDERSTORM, AdvisoryLevel.WARNING, at(TOMORROW.plusDays(1), 2),
                        at(TOMORROW.plusDays(1), 3), 1500.0, "J/kg"));
    }

    @Test
    void frostAtNightOrWithSnow() {
        List<Advisory> result = rules.evaluate(series((t, m) -> {
            // Đêm mai 02-04 giờ (isDay thiếu: theo giờ địa phương) 1,5 °C; trưa 12 giờ 1 °C nhưng ban ngày (isDay = true).
            if (t.toLocalDate().equals(TOMORROW) && t.getHour() >= 2 && t.getHour() <= 4) {
                m.temp = t.getHour() == 3 ? 1.2 : 1.5;
                m.dew = -3.0;
            }
            if (t.toLocalDate().equals(TOMORROW) && t.getHour() == 12) {
                m.temp = 1.0;
                m.dew = -3.0;
                m.isDay = true;
            }
        }), NOW);
        assertThat(result).containsExactly(new Advisory(AdvisoryType.FROST, AdvisoryLevel.WARNING, at(TOMORROW, 2),
                at(TOMORROW, 5), 1.2, "°C"));
        // Có tuyết: FROST dù nhiệt độ 3 °C; isDay = false thì 2 °C lúc 19 giờ cũng tính.
        assertThat(rules.evaluate(series((t, m) -> {
            if (t.equals(TOMORROW.atTime(13, 0))) {
                m.temp = 3.0;
                m.dew = 0.0;
                m.snowfall = 0.4;
            }
        }), NOW)).containsExactly(new Advisory(AdvisoryType.FROST, AdvisoryLevel.WARNING, at(TOMORROW, 13), at(TOMORROW, 14),
                3.0, "°C"));
        assertThat(rules.evaluate(series((t, m) -> {
            if (t.equals(TODAY.atTime(19, 0))) {
                m.temp = 2.0;
                m.dew = -1.0;
                m.isDay = false;
            }
        }), NOW)).extracting(Advisory::type).containsExactly(AdvisoryType.FROST);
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
        assertThat(rules.roughSea(hours.stream().map(h -> new MarineForecast.Hour(h.time(), Math.min(2.4, h.waveHeight()),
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
        return new TropicalCyclone.TrackPoint(time, 16.0, 110.0, wind, StormCategory.STORM, time.isAfter(NOW), distanceKm,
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
