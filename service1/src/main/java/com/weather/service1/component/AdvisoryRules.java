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
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.DoubleBinaryOperator;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/**
 * Luật cảnh báo / gợi ý từ một lượt dự báo theo giờ của một vùng (thuần: không I/O, thời điểm "now" truyền vào;
 * ngưỡng ở app.advisory.*, giờ địa phương theo app.weather.timezone).
 * <p>Ngưỡng mặc định theo Quyết định 18/2021/QĐ-TTg ngày 22/4/2021 của Thủ tướng Chính phủ quy định về dự báo, cảnh báo,
 * truyền tin thiên tai và cấp độ rủi ro thiên tai:
 * <ul>
 *   <li>nắng nóng: nhiệt độ cao nhất ngày &ge; 35 °C (HEAT), nắng nóng gay gắt &ge; 37 °C (HEAT_SEVERE), đặc biệt gay gắt
 *       &ge; 39 °C (HEAT_EXTREME, DANGER);</li>
 *   <li>rét đậm: nhiệt độ trung bình ngày &le; 15 °C (COLD), rét hại &le; 13 °C (COLD_SEVERE, DANGER); chỉ tính ngày đủ
 *       app.advisory.cold.min-hours giờ;</li>
 *   <li>mưa lớn: tổng lượng mưa &ge; 50 mm trong 24 giờ trượt bất kỳ (HEAVY_RAIN WARNING), &ge; 100 mm (DANGER);</li>
 *   <li>gió mạnh (thang Beaufort): gió &ge; 39 km/h (cấp 6) hoặc gió giật &ge; 50 km/h (cấp 7) trong &ge; 1 giờ (STRONG_WIND
 *       WARNING), gió &ge; 62 km/h (cấp 8, DANGER).</li>
 * </ul>
 * Nồm ẩm (HUMID: độ ẩm &ge; 90 % và nhiệt độ − điểm sương &le; 1,5 °C trong &ge; 3 giờ liên tiếp) và sương mù (FOG: tầm nhìn
 * &lt; 1000 m trong &ge; 1 giờ) là gợi ý INFO theo ngưỡng kinh nghiệm.
 * <p>Khung đánh giá: các giờ từ giờ hiện tại tới app.advisory.horizon-hours giờ sau. Luật theo ngày (nắng nóng, rét) dùng mọi
 * giờ của ngày địa phương có giờ nằm trong khung (lượt dự báo gồm cả các giờ đã qua của hôm nay). Lượng mưa của Open-Meteo
 * tại mốc T là tổng của giờ trước đó (T−1h, T]. Chỉ trả cảnh báo chưa kết thúc (to &gt; now), sắp theo level giảm dần rồi from.
 */
@Component
public class AdvisoryRules {

    private static final Duration HOUR = Duration.ofHours(1);
    private static final Comparator<Advisory> ORDER = Comparator.comparing(Advisory::level, Comparator.reverseOrder())
            .thenComparing(Advisory::from)
            .thenComparing(Advisory::type);

    private final AppProperties.AdvisoryProps props;
    private final ZoneId zone;

    public AdvisoryRules(AppProperties props) {
        this.props = props.getAdvisory();
        this.zone = ZoneId.of(props.getWeather().getTimezone());
    }

    /** Cảnh báo đang hiệu lực / sắp tới của một vùng; {@code series}: một lượt phát hành, mỗi giờ một điểm. */
    public List<Advisory> evaluate(List<HourlyForecast> series, Instant now) {
        List<HourlyForecast> all = sorted(series);
        Instant hourStart = now.truncatedTo(ChronoUnit.HOURS);
        Instant horizonEnd = hourStart.plus(Math.max(1, props.getHorizonHours()), ChronoUnit.HOURS);
        // Chỉ số tức thời (nhiệt độ, gió, độ ẩm, tầm nhìn): mốc T đại diện cho giờ [T, T+1h).
        List<HourlyForecast> upcoming = all.stream()
                .filter(f -> !f.getForecastTime().isBefore(hourStart) && f.getForecastTime().isBefore(horizonEnd)).toList();
        // Lượng mưa: mốc T là tổng của (T−1h, T].
        List<HourlyForecast> rain = all.stream()
                .filter(f -> f.getForecastTime().isAfter(hourStart) && !f.getForecastTime().isAfter(horizonEnd)).toList();
        TreeSet<LocalDate> days = new TreeSet<>();
        upcoming.forEach(f -> days.add(localDate(f)));
        // Luật theo ngày: mọi giờ của ngày (kể cả giờ đã qua của hôm nay) nhưng không quá cuối khung.
        Map<LocalDate, List<HourlyForecast>> byDay = new TreeMap<>();
        all.stream().filter(f -> f.getForecastTime().isBefore(horizonEnd))
                .forEach(f -> byDay.computeIfAbsent(localDate(f), d -> new ArrayList<>()).add(f));

        List<Advisory> out = new ArrayList<>();
        out.addAll(heat(days, byDay));
        out.addAll(cold(days, byDay));
        out.addAll(heavyRain(rain));
        out.addAll(strongWind(upcoming));
        out.addAll(humid(upcoming));
        out.addAll(fog(upcoming));
        return out.stream().filter(a -> a.to().isAfter(now)).sorted(ORDER).toList();
    }

    /**
     * Mưa trong từng khung giờ đi làm của hôm nay và ngày mai (giờ địa phương), theo thứ tự ngày rồi thứ tự khung: các mốc T
     * với start &lt; T &le; end (bỏ phần đã qua của khung đang diễn ra); khung đã kết thúc hoặc không có dữ liệu bị bỏ.
     * {@code windows} đã hợp lệ ("HH:mm", start &lt; end).
     */
    public List<CommuteOutlook> commute(List<HourlyForecast> series, List<CommuteWindow> windows, Instant now) {
        List<HourlyForecast> all = sorted(series);
        Instant hourStart = now.truncatedTo(ChronoUnit.HOURS);
        LocalDate today = LocalDate.ofInstant(now, zone);
        List<CommuteOutlook> out = new ArrayList<>();
        for (CommuteOutlook.Day day : CommuteOutlook.Day.values()) {
            LocalDate date = day == CommuteOutlook.Day.TODAY ? today : today.plusDays(1);
            for (CommuteWindow w : windows) {
                Instant start = date.atTime(CommuteWindowUtils.time(w.start())).atZone(zone).toInstant();
                Instant end = date.atTime(CommuteWindowUtils.time(w.end())).atZone(zone).toInstant();
                if (!end.isAfter(now)) {
                    continue;
                }
                Instant lower = start.isAfter(hourStart) ? start : hourStart;
                List<HourlyForecast> pts = all.stream()
                        .filter(f -> f.getForecastTime().isAfter(lower) && !f.getForecastTime().isAfter(end)).toList();
                if (pts.isEmpty()) {
                    continue;
                }
                OptionalDouble prob = pts.stream().map(f -> f.getMetrics().precipitationProbability())
                        .filter(Objects::nonNull).mapToDouble(Double::doubleValue).max();
                Double maxProbability = prob.isPresent() ? prob.getAsDouble() : null;
                double sum = round1(pts.stream().mapToDouble(f -> value(f.getMetrics().precipitation())).sum());
                out.add(new CommuteOutlook(day, date, w.start(), w.end(), maxProbability, sum, verdict(maxProbability, sum)));
            }
        }
        return out;
    }

    /** DRY: xác suất &lt; dry-probability và lượng mưa &lt; dry-precipitation; MAYBE: xác suất &lt; rain-probability; còn lại RAIN. */
    private CommuteVerdict verdict(Double maxProbability, double sum) {
        AppProperties.Commute c = props.getCommute();
        double p = maxProbability == null ? 0 : maxProbability;
        if (p < c.getDryProbability() && sum < c.getDryPrecipitation()) {
            return CommuteVerdict.DRY;
        }
        return p < c.getRainProbability() ? CommuteVerdict.MAYBE : CommuteVerdict.RAIN;
    }

    // ---------------------------------------------------------------- luật theo ngày

    private List<Advisory> heat(Collection<LocalDate> days, Map<LocalDate, List<HourlyForecast>> byDay) {
        AppProperties.Heat h = props.getHeat();
        List<DayHit> hits = new ArrayList<>();
        for (LocalDate d : days) {
            List<HourlyForecast> hot = byDay.getOrDefault(d, List.of()).stream()
                    .filter(f -> f.getMetrics().temp() != null && f.getMetrics().temp() >= h.getWarning()).toList();
            if (!hot.isEmpty()) {
                double max = hot.stream().mapToDouble(f -> f.getMetrics().temp()).max().orElseThrow();
                hits.add(new DayHit(d, hot.get(0).getForecastTime(), hot.get(hot.size() - 1).getForecastTime().plus(HOUR), max));
            }
        }
        return merge(hits, Math::max).stream().map(e -> {
            if (e.peak() >= h.getExtreme()) {
                return advisory(AdvisoryType.HEAT_EXTREME, AdvisoryLevel.DANGER, e, "°C");
            }
            return advisory(e.peak() >= h.getSevere() ? AdvisoryType.HEAT_SEVERE : AdvisoryType.HEAT, AdvisoryLevel.WARNING, e, "°C");
        }).toList();
    }

    private List<Advisory> cold(Collection<LocalDate> days, Map<LocalDate, List<HourlyForecast>> byDay) {
        AppProperties.Cold c = props.getCold();
        List<DayHit> hits = new ArrayList<>();
        for (LocalDate d : days) {
            double[] temps = byDay.getOrDefault(d, List.of()).stream().map(f -> f.getMetrics().temp())
                    .filter(Objects::nonNull).mapToDouble(Double::doubleValue).toArray();
            if (temps.length == 0 || temps.length < c.getMinHours()) {
                continue;
            }
            double mean = round1(Arrays.stream(temps).average().orElseThrow());
            if (mean <= c.getWarning()) {
                hits.add(new DayHit(d, d.atStartOfDay(zone).toInstant(), d.plusDays(1).atStartOfDay(zone).toInstant(), mean));
            }
        }
        return merge(hits, Math::min).stream()
                .map(e -> e.peak() <= c.getSevere()
                        ? advisory(AdvisoryType.COLD_SEVERE, AdvisoryLevel.DANGER, e, "°C")
                        : advisory(AdvisoryType.COLD, AdvisoryLevel.WARNING, e, "°C"))
                .toList();
    }

    /** Gộp các ngày liên tiếp thành một đợt (from của ngày đầu, to của ngày cuối, đỉnh gộp bằng {@code combine}). */
    private static List<DayHit> merge(List<DayHit> hits, DoubleBinaryOperator combine) {
        List<DayHit> out = new ArrayList<>();
        for (DayHit hit : hits) {
            DayHit last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.lastDay().plusDays(1).equals(hit.lastDay())) {
                out.set(out.size() - 1, new DayHit(hit.lastDay(), last.from(), hit.to(), combine.applyAsDouble(last.peak(), hit.peak())));
            } else {
                out.add(hit);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- luật theo giờ

    private List<Advisory> heavyRain(List<HourlyForecast> pts) {
        AppProperties.HeavyRain r = props.getHeavyRain();
        Duration window = Duration.ofHours(Math.max(1, r.getWindowHours()));
        int n = pts.size();
        double[] sums = new double[n];
        boolean[] covered = new boolean[n];
        for (int i = 0; i < n; i++) {
            Instant end = pts.get(i).getForecastTime().plus(window);
            double s = 0;
            int j = i;
            while (j < n && pts.get(j).getForecastTime().isBefore(end)) {
                s += value(pts.get(j).getMetrics().precipitation());
                j++;
            }
            sums[i] = round1(s);
            if (sums[i] >= r.getWarning()) {
                for (int k = i; k < j; k++) {
                    covered[k] = true;
                }
            }
        }
        List<Advisory> out = new ArrayList<>();
        int i = 0;
        while (i < n) {
            if (!covered[i]) {
                i++;
                continue;
            }
            int runStart = i;
            while (i < n && covered[i]) {
                i++;
            }
            int runEnd = i - 1;
            double peak = 0;
            for (int k = runStart; k <= runEnd; k++) {
                if (sums[k] >= r.getWarning()) {
                    peak = Math.max(peak, sums[k]);
                }
            }
            int a = runStart;
            int b = runEnd;
            while (a <= b && value(pts.get(a).getMetrics().precipitation()) < r.getWetHourMin()) {
                a++;
            }
            while (b >= a && value(pts.get(b).getMetrics().precipitation()) < r.getWetHourMin()) {
                b--;
            }
            if (a > b) {
                continue;
            }
            out.add(new Advisory(AdvisoryType.HEAVY_RAIN, peak >= r.getDanger() ? AdvisoryLevel.DANGER : AdvisoryLevel.WARNING,
                    pts.get(a).getForecastTime().minus(HOUR), pts.get(b).getForecastTime(), peak, "mm"));
        }
        return out;
    }

    private List<Advisory> strongWind(List<HourlyForecast> pts) {
        AppProperties.StrongWind w = props.getStrongWind();
        Predicate<ForecastMetrics> windy = m -> (m.windSpeed() != null && m.windSpeed() >= w.getSpeed())
                || (m.windGusts() != null && m.windGusts() >= w.getGust());
        List<Advisory> out = new ArrayList<>();
        for (List<HourlyForecast> run : runs(pts, windy, w.getMinHours())) {
            boolean danger = run.stream().anyMatch(f -> f.getMetrics().windSpeed() != null
                    && f.getMetrics().windSpeed() >= w.getDangerSpeed());
            // Đỉnh: gió giật lớn nhất (giờ không có gió giật thì lấy tốc độ gió).
            double peak = peak(run, f -> Math.max(value(f.getMetrics().windSpeed()),
                    f.getMetrics().windGusts() == null ? 0 : f.getMetrics().windGusts()), true);
            out.add(span(AdvisoryType.STRONG_WIND, danger ? AdvisoryLevel.DANGER : AdvisoryLevel.WARNING, run, peak, "km/h"));
        }
        return out;
    }

    private List<Advisory> humid(List<HourlyForecast> pts) {
        AppProperties.Humid h = props.getHumid();
        // Chỉ miền Bắc / Bắc Trung Bộ, đúng mùa nồm (xem AppProperties.Humid).
        if (pts.isEmpty() || !h.getRegionCodes().contains(pts.get(0).getRegionCode())) {
            return List.of();
        }
        Predicate<ForecastMetrics> damp = m -> m.humidity() != null && m.temp() != null && m.dewPoint() != null
                && m.humidity() >= h.getHumidity() && round1(m.temp() - m.dewPoint()) <= h.getDewPointSpread();
        return runs(pts, damp, h.getMinHours()).stream()
                .filter(run -> h.getMonths().contains(LocalDate.ofInstant(run.get(0).getForecastTime(), zone).getMonthValue()))
                .map(run -> span(AdvisoryType.HUMID, AdvisoryLevel.INFO, run, peak(run, f -> f.getMetrics().humidity(), true), "%"))
                .toList();
    }

    private List<Advisory> fog(List<HourlyForecast> pts) {
        AppProperties.Fog fg = props.getFog();
        Predicate<ForecastMetrics> foggy = m -> m.visibility() != null && m.visibility() < fg.getVisibility();
        return runs(pts, foggy, fg.getMinHours()).stream()
                .map(run -> span(AdvisoryType.FOG, AdvisoryLevel.INFO, run, peak(run, f -> f.getMetrics().visibility(), false), "m"))
                .toList();
    }

    /** Các đoạn giờ liên tiếp (cách nhau đúng 1 giờ) thỏa {@code hit}, dài tối thiểu {@code minHours} giờ. */
    private static List<List<HourlyForecast>> runs(List<HourlyForecast> pts, Predicate<ForecastMetrics> hit, int minHours) {
        List<List<HourlyForecast>> out = new ArrayList<>();
        List<HourlyForecast> current = null;
        HourlyForecast prev = null;
        for (HourlyForecast f : pts) {
            if (hit.test(f.getMetrics())) {
                boolean contiguous = prev != null && current != null
                        && Duration.between(prev.getForecastTime(), f.getForecastTime()).equals(HOUR);
                if (!contiguous) {
                    current = new ArrayList<>();
                    out.add(current);
                }
                current.add(f);
            } else {
                current = null;
            }
            prev = f;
        }
        int min = Math.max(1, minHours);
        return out.stream().filter(r -> r.size() >= min).toList();
    }

    /** Khoảng [mốc đầu, mốc cuối + 1h) của một đoạn chỉ số tức thời. */
    private static Advisory span(AdvisoryType type, AdvisoryLevel level, List<HourlyForecast> run, double peak, String unit) {
        return new Advisory(type, level, run.get(0).getForecastTime(), run.get(run.size() - 1).getForecastTime().plus(HOUR),
                round1(peak), unit);
    }

    private static double peak(List<HourlyForecast> run, ToDoubleFunction<HourlyForecast> value, boolean max) {
        var stream = run.stream().mapToDouble(value);
        return (max ? stream.max() : stream.min()).orElseThrow();
    }

    private static Advisory advisory(AdvisoryType type, AdvisoryLevel level, DayHit e, String unit) {
        return new Advisory(type, level, e.from(), e.to(), round1(e.peak()), unit);
    }

    private LocalDate localDate(HourlyForecast f) {
        return LocalDate.ofInstant(f.getForecastTime(), zone);
    }

    private static List<HourlyForecast> sorted(List<HourlyForecast> series) {
        return series.stream().filter(f -> f.getForecastTime() != null && f.getMetrics() != null)
                .sorted(Comparator.comparing(HourlyForecast::getForecastTime)).toList();
    }

    private static double value(Double v) {
        return v == null ? 0 : v;
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    /** Một ngày (hoặc đợt nhiều ngày liên tiếp, lastDay = ngày cuối) vượt ngưỡng. */
    private record DayHit(LocalDate lastDay, Instant from, Instant to, double peak) {
    }
}
