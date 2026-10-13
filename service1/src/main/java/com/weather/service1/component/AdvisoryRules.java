package com.weather.service1.component;

import com.weather.service1.config.AppProperties;
import com.weather.service1.model.Advisory;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.AdvisoryType;
import com.weather.service1.model.CommuteOutlook;
import com.weather.service1.model.CommuteVerdict;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.DailyOutlook;
import com.weather.service1.model.FloodLevel;
import com.weather.service1.model.FloodOutlook;
import com.weather.service1.model.ForecastMetrics;
import com.weather.service1.model.ForecastPoint;
import com.weather.service1.model.MarineForecast;
import com.weather.service1.model.RiverDischarge;
import com.weather.service1.model.TropicalCyclone;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.DoubleBinaryOperator;
import java.util.function.Function;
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
 * &lt; 1000 m trong &ge; 1 giờ) là gợi ý INFO theo ngưỡng kinh nghiệm. Dông sét (THUNDERSTORM: thunderRisk của service2 &ge;
 * VERY_HIGH là WARNING, kèm CAPE &ge; 4000 J/kg hoặc mưa đá là DANGER) gộp mỗi ngày địa phương một mục như bản tin ("chiều tối nay
 * có dông"): từ giờ nguy cơ đầu tiên tới
 * hết giờ nguy cơ cuối cùng trong ngày, mức cao nhất, đỉnh CAPE lớn nhất. Sương muối / băng giá (FROST: nhiệt độ ban đêm
 * &le; 2 °C hoặc có tuyết, WARNING) theo đoạn giờ liên tiếp.
 * <p>Ngoài chuỗi dự báo của tỉnh: biển động ({@link #roughSea}, điểm ngoài khơi của tỉnh ven biển), bão ({@link #storms}, theo
 * đường đi GDACS đã tính khoảng cách), lũ sông ({@link #floods}, lưu lượng GloFAS so với ngưỡng P90 / P98 của trạm).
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
    private final AppProperties.MarineProps marine;
    private final AppProperties.StormProps storm;
    private final AppProperties.FloodProps flood;
    private final HazardScales scales;
    private final ZoneId zone;

    public AdvisoryRules(AppProperties props) {
        this.props = props.getAdvisory();
        this.marine = props.getMarine();
        this.storm = props.getStorm();
        this.flood = props.getFlood();
        this.scales = new HazardScales(props);
        this.zone = ZoneId.of(props.getWeather().getTimezone());
    }

    /** Cảnh báo đang hiệu lực / sắp tới của một vùng; {@code series}: một lượt phát hành, mỗi giờ một điểm. */
    public List<Advisory> evaluate(List<ForecastPoint> series, Instant now) {
        List<ForecastPoint> all = sorted(series);
        Instant hourStart = now.truncatedTo(ChronoUnit.HOURS);
        Instant horizonEnd = hourStart.plus(Math.max(1, props.getHorizonHours()), ChronoUnit.HOURS);
        // Chỉ số tức thời (nhiệt độ, gió, độ ẩm, tầm nhìn): mốc T đại diện cho giờ [T, T+1h).
        List<ForecastPoint> upcoming = all.stream()
                .filter(f -> !f.getForecastTime().isBefore(hourStart) && f.getForecastTime().isBefore(horizonEnd)).toList();
        // Lượng mưa: mốc T là tổng của (T−1h, T].
        List<ForecastPoint> rain = all.stream()
                .filter(f -> f.getForecastTime().isAfter(hourStart) && !f.getForecastTime().isAfter(horizonEnd)).toList();
        TreeSet<LocalDate> days = new TreeSet<>();
        upcoming.forEach(f -> days.add(localDate(f)));
        // Luật theo ngày: mọi giờ của ngày (kể cả giờ đã qua của hôm nay) nhưng không quá cuối khung.
        Map<LocalDate, List<ForecastPoint>> byDay = new TreeMap<>();
        all.stream().filter(f -> f.getForecastTime().isBefore(horizonEnd))
                .forEach(f -> byDay.computeIfAbsent(localDate(f), d -> new ArrayList<>()).add(f));

        List<Advisory> out = new ArrayList<>();
        out.addAll(heat(days, byDay));
        out.addAll(cold(days, byDay));
        out.addAll(heavyRain(rain));
        out.addAll(strongWind(upcoming));
        out.addAll(humid(upcoming));
        out.addAll(fog(upcoming));
        out.addAll(thunderstorm(upcoming));
        out.addAll(frost(upcoming));
        return finish(out, now);
    }

    /** Chỉ giữ cảnh báo chưa kết thúc (to &gt; now), sắp theo level giảm dần rồi from, loại. */
    public List<Advisory> finish(Collection<Advisory> advisories, Instant now) {
        return advisories.stream().filter(a -> a.to().isAfter(now)).sorted(ORDER).toList();
    }

    /**
     * Biển động (ROUGH_SEA) của một tỉnh ven biển theo các giờ dự báo của điểm ngoài khơi (COAST): các giờ trong khung
     * horizon-hours có sóng &ge; app.marine.warning-height liên tiếp &ge; app.advisory.rough-sea.min-hours giờ; DANGER khi có giờ
     * &ge; danger-height. peakValue = sóng lớn nhất (m).
     */
    public List<Advisory> roughSea(List<MarineForecast.Hour> hours, Instant now) {
        Instant hourStart = now.truncatedTo(ChronoUnit.HOURS);
        Instant horizonEnd = hourStart.plus(Math.max(1, props.getHorizonHours()), ChronoUnit.HOURS);
        List<MarineForecast.Hour> upcoming = hours.stream()
                .filter(h -> h.time() != null && !h.time().isBefore(hourStart) && h.time().isBefore(horizonEnd))
                .sorted(Comparator.comparing(MarineForecast.Hour::time)).toList();
        List<Advisory> out = new ArrayList<>();
        for (List<MarineForecast.Hour> run : runs(upcoming, MarineForecast.Hour::time,
                h -> h.waveHeight() != null && h.waveHeight() >= marine.getWarningHeight(), props.getRoughSea().getMinHours())) {
            double peak = run.stream().mapToDouble(MarineForecast.Hour::waveHeight).max().orElseThrow();
            AdvisoryLevel level = peak >= marine.getDangerHeight() ? AdvisoryLevel.DANGER : AdvisoryLevel.WARNING;
            out.add(new Advisory(AdvisoryType.ROUGH_SEA, level, run.get(0).time(), run.get(run.size() - 1).time().plus(HOUR),
                    round1(peak), "m"));
        }
        return finish(out, now);
    }

    /**
     * Bão / áp thấp nhiệt đới (STORM) theo mã tỉnh: với mỗi cơn bão còn hoạt động và affectsVietnam, xét vị trí hiện tại + các
     * điểm dự báo tới now + app.storm.warning-window; điểm thỏa khi cách đất liền / Hoàng Sa / Trường Sa &le; affect-km hoặc
     * nằm trong Biển Đông. Có điểm thỏa -> WARNING cho các tỉnh ven biển gần đường đi (regionCodes của điểm, &le; region-km);
     * DANGER khi có điểm dự báo trong danger-window cách &le; danger-km. from / to = điểm thỏa đầu / cuối (+ advisory-tail),
     * peakValue = gió lớn nhất (km/h) trong các điểm thỏa.
     */
    public Map<String, List<Advisory>> storms(List<TropicalCyclone> storms, Instant now) {
        Map<String, List<Advisory>> out = new TreeMap<>();
        Instant warningEnd = now.plus(storm.getWarningWindow());
        Instant dangerEnd = now.plus(storm.getDangerWindow());
        for (TropicalCyclone s : storms) {
            if (!s.isActive() || !s.isAffectsVietnam() || s.getTrack() == null || s.getPosition() == null) {
                continue;
            }
            Instant from = s.getPosition().time();
            List<TropicalCyclone.TrackPoint> candidates = s.getTrack().stream()
                    .filter(p -> p.time() != null && !p.time().isBefore(from) && !p.time().isAfter(warningEnd))
                    .sorted(Comparator.comparing(TropicalCyclone.TrackPoint::time)).toList();
            List<TropicalCyclone.TrackPoint> hits = candidates.stream()
                    .filter(p -> p.inEastSea() || (p.distanceKm() != null && p.distanceKm() <= storm.getAffectKm())).toList();
            if (hits.isEmpty()) {
                continue;
            }
            boolean danger = candidates.stream().anyMatch(p -> !p.time().isAfter(dangerEnd)
                    && p.distanceKm() != null && p.distanceKm() <= storm.getDangerKm());
            double peak = hits.stream().mapToDouble(p -> value(p.windKmh())).max().orElse(0);
            Advisory a = new Advisory(AdvisoryType.STORM, danger ? AdvisoryLevel.DANGER : AdvisoryLevel.WARNING,
                    hits.get(0).time(), hits.get(hits.size() - 1).time().plus(storm.getAdvisoryTail()), round1(peak), "km/h");
            if (!a.to().isAfter(now)) {
                continue;
            }
            TreeSet<String> regions = new TreeSet<>();
            hits.forEach(p -> regions.addAll(p.regionCodes() == null ? List.of() : p.regionCodes()));
            regions.forEach(code -> out.computeIfAbsent(code, k -> new ArrayList<>()).add(a));
        }
        return out;
    }

    /**
     * Lũ sông (FLOOD) theo mã tỉnh: mỗi ngày trong app.flood.outlook-days ngày từ hôm nay lấy mức cao nhất trong các trạm của
     * tỉnh (lưu lượng so với ngưỡng P90 / P98 của trạm, trạm chưa có ngưỡng bị bỏ); các ngày liên tiếp đạt HIGH gộp một đợt,
     * DANGER khi có ngày VERY_HIGH. from / to = đầu ngày đầu / đầu ngày sau ngày cuối, peakValue = lưu lượng lớn nhất (m³/s) của
     * trạm đạt mức cao nhất.
     */
    public Map<String, List<Advisory>> floods(List<FloodOutlook> stations, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, zone);
        LocalDate end = today.plusDays(Math.max(1, flood.getOutlookDays()));
        // tỉnh -> ngày -> (mức, lưu lượng) cao nhất
        Map<String, TreeMap<LocalDate, DayLevel>> byProvince = new LinkedHashMap<>();
        for (FloodOutlook st : stations) {
            if (st.provinceCode() == null || st.thresholds() == null || st.days() == null) {
                continue;
            }
            for (RiverDischarge.Day d : st.days()) {
                LocalDate date = parseDate(d.date());
                FloodLevel level = scales.floodLevel(d.discharge(), st.thresholds());
                if (date == null || level == null || level == FloodLevel.NORMAL || date.isBefore(today) || !date.isBefore(end)) {
                    continue;
                }
                byProvince.computeIfAbsent(st.provinceCode(), k -> new TreeMap<>())
                        .merge(date, new DayLevel(level, d.discharge()), DayLevel::higher);
            }
        }
        Map<String, List<Advisory>> out = new TreeMap<>();
        byProvince.forEach((code, days) -> {
            List<Advisory> list = new ArrayList<>();
            LocalDate runStart = null;
            LocalDate prev = null;
            DayLevel top = null;
            for (Map.Entry<LocalDate, DayLevel> e : days.entrySet()) {
                if (prev != null && !prev.plusDays(1).equals(e.getKey())) {
                    list.add(floodAdvisory(runStart, prev, top));
                    runStart = null;
                    top = null;
                }
                if (runStart == null) {
                    runStart = e.getKey();
                }
                top = top == null ? e.getValue() : top.higher(e.getValue());
                prev = e.getKey();
            }
            if (runStart != null) {
                list.add(floodAdvisory(runStart, prev, top));
            }
            List<Advisory> active = finish(list, now);
            if (!active.isEmpty()) {
                out.put(code, active);
            }
        });
        return out;
    }

    private Advisory floodAdvisory(LocalDate first, LocalDate last, DayLevel top) {
        return new Advisory(AdvisoryType.FLOOD, top.level() == FloodLevel.VERY_HIGH ? AdvisoryLevel.DANGER : AdvisoryLevel.WARNING,
                first.atStartOfDay(zone).toInstant(), last.plusDays(1).atStartOfDay(zone).toInstant(), round1(top.discharge()),
                "m³/s");
    }

    private static LocalDate parseDate(String date) {
        try {
            return date == null ? null : LocalDate.parse(date);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Mưa trong từng khung giờ đi làm của hôm nay và ngày mai (giờ địa phương), theo thứ tự ngày rồi thứ tự khung: các mốc T
     * với start &lt; T &le; end (bỏ phần đã qua của khung đang diễn ra); khung đã kết thúc hoặc không có dữ liệu bị bỏ.
     * {@code windows} đã hợp lệ ("HH:mm", start &lt; end).
     */
    public List<CommuteOutlook> commute(List<ForecastPoint> series, List<CommuteWindow> windows, Instant now) {
        List<ForecastPoint> all = sorted(series);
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
                List<ForecastPoint> pts = all.stream()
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

    /**
     * Tóm tắt ngày {@code date} (giờ địa phương) của một tỉnh cho bản tin sáng: nhiệt độ thấp / cao nhất và xác suất mưa lớn nhất
     * của các mốc T trong ngày, tổng lượng mưa các mốc start &lt; T &le; hết ngày; {@code advisories} (cảnh báo đang hiệu lực của
     * tỉnh) giữ những cảnh báo giao với ngày đó, mức cao nhất trước. Không có nhiệt độ nào trong ngày -> empty.
     */
    public Optional<DailyOutlook> daily(String regionCode, List<ForecastPoint> series, LocalDate date, List<Advisory> advisories) {
        List<ForecastPoint> all = sorted(series);
        Instant start = date.atStartOfDay(zone).toInstant();
        Instant end = date.plusDays(1).atStartOfDay(zone).toInstant();
        List<ForecastPoint> day = all.stream()
                .filter(f -> !f.getForecastTime().isBefore(start) && f.getForecastTime().isBefore(end)).toList();
        double[] temps = day.stream().map(f -> f.getMetrics().temp()).filter(Objects::nonNull).mapToDouble(Double::doubleValue).toArray();
        if (temps.length == 0) {
            return Optional.empty();
        }
        OptionalDouble prob = day.stream().map(f -> f.getMetrics().precipitationProbability())
                .filter(Objects::nonNull).mapToDouble(Double::doubleValue).max();
        double sum = round1(all.stream().filter(f -> f.getForecastTime().isAfter(start) && !f.getForecastTime().isAfter(end))
                .mapToDouble(f -> value(f.getMetrics().precipitation())).sum());
        List<Advisory> overlapping = advisories.stream().filter(a -> a.from().isBefore(end) && a.to().isAfter(start))
                .sorted(ORDER).toList();
        return Optional.of(new DailyOutlook(regionCode, date, round1(Arrays.stream(temps).min().orElseThrow()),
                round1(Arrays.stream(temps).max().orElseThrow()), prob.isPresent() ? prob.getAsDouble() : null, sum, overlapping));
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

    private List<Advisory> heat(Collection<LocalDate> days, Map<LocalDate, List<ForecastPoint>> byDay) {
        AppProperties.Heat h = props.getHeat();
        List<DayHit> hits = new ArrayList<>();
        for (LocalDate d : days) {
            List<ForecastPoint> hot = byDay.getOrDefault(d, List.of()).stream()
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

    private List<Advisory> cold(Collection<LocalDate> days, Map<LocalDate, List<ForecastPoint>> byDay) {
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

    private List<Advisory> heavyRain(List<ForecastPoint> pts) {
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

    private List<Advisory> strongWind(List<ForecastPoint> pts) {
        AppProperties.StrongWind w = props.getStrongWind();
        Predicate<ForecastMetrics> windy = m -> (m.windSpeed() != null && m.windSpeed() >= w.getSpeed())
                || (m.windGusts() != null && m.windGusts() >= w.getGust());
        List<Advisory> out = new ArrayList<>();
        for (List<ForecastPoint> run : runs(pts, windy, w.getMinHours())) {
            boolean danger = run.stream().anyMatch(f -> f.getMetrics().windSpeed() != null
                    && f.getMetrics().windSpeed() >= w.getDangerSpeed());
            // Đỉnh: gió giật lớn nhất (giờ không có gió giật thì lấy tốc độ gió).
            double peak = peak(run, f -> Math.max(value(f.getMetrics().windSpeed()),
                    f.getMetrics().windGusts() == null ? 0 : f.getMetrics().windGusts()), true);
            out.add(span(AdvisoryType.STRONG_WIND, danger ? AdvisoryLevel.DANGER : AdvisoryLevel.WARNING, run, peak, "km/h"));
        }
        return out;
    }

    private List<Advisory> humid(List<ForecastPoint> pts) {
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

    /**
     * Dông có tính cục bộ, nguy cơ lên xuống từng giờ nên gộp theo ngày địa phương (tránh mỗi tỉnh nhiều mục rời rạc): các giờ
     * nguy cơ &ge; warning-risk của một ngày (tối thiểu min-hours giờ) thành một mục [giờ đầu, giờ cuối + 1h).
     */
    private List<Advisory> thunderstorm(List<ForecastPoint> pts) {
        AppProperties.Thunderstorm t = props.getThunderstorm();
        Map<LocalDate, List<ForecastPoint>> riskyByDay = new TreeMap<>();
        pts.stream().filter(f -> f.getMetrics().thunderRisk() != null && f.getMetrics().thunderRisk().atLeast(t.getWarningRisk()))
                .forEach(f -> riskyByDay.computeIfAbsent(localDate(f), d -> new ArrayList<>()).add(f));
        return riskyByDay.values().stream().filter(day -> day.size() >= Math.max(1, t.getMinHours())).map(day -> {
            boolean danger = day.stream().anyMatch(f -> severeThunder(f.getMetrics(), t));
            // Đỉnh: CAPE lớn nhất (J/kg); giờ không có CAPE tính 0.
            return span(AdvisoryType.THUNDERSTORM, danger ? AdvisoryLevel.DANGER : AdvisoryLevel.WARNING, day,
                    peak(day, f -> value(f.getMetrics().cape()), true), "J/kg");
        }).toList();
    }

    /** Giờ dông rất mạnh: mức &ge; danger-risk và (CAPE &ge; danger-cape hoặc mã mưa đá). */
    private static boolean severeThunder(ForecastMetrics m, AppProperties.Thunderstorm t) {
        boolean energetic = m.cape() != null && m.cape() >= t.getDangerCape();
        boolean hail = m.weatherCode() != null && t.getHailCodes().contains(m.weatherCode());
        return m.thunderRisk().atLeast(t.getDangerRisk()) && (energetic || hail);
    }

    private List<Advisory> frost(List<ForecastPoint> pts) {
        AppProperties.Frost fr = props.getFrost();
        Predicate<ForecastPoint> frosty = f -> {
            ForecastMetrics m = f.getMetrics();
            boolean snow = m.snowfall() != null && m.snowfall() > fr.getSnowfall();
            boolean cold = m.temp() != null && m.temp() <= fr.getTemp() && night(f);
            return snow || cold;
        };
        return runs(pts, ForecastPoint::getForecastTime, frosty, fr.getMinHours()).stream()
                .map(run -> span(AdvisoryType.FROST, AdvisoryLevel.WARNING, run, run.stream().map(f -> f.getMetrics().temp())
                        .filter(Objects::nonNull).mapToDouble(Double::doubleValue).min().orElse(0), "°C"))
                .toList();
    }

    /** Ban đêm theo isDay của service2; thiếu thì theo giờ địa phương ngoài [day-start-hour, day-end-hour). */
    private boolean night(ForecastPoint f) {
        if (f.getMetrics().isDay() != null) {
            return !f.getMetrics().isDay();
        }
        int hour = f.getForecastTime().atZone(zone).getHour();
        return hour < props.getFrost().getDayStartHour() || hour >= props.getFrost().getDayEndHour();
    }

    private List<Advisory> fog(List<ForecastPoint> pts) {
        AppProperties.Fog fg = props.getFog();
        Predicate<ForecastMetrics> foggy = m -> m.visibility() != null && m.visibility() < fg.getVisibility();
        return runs(pts, foggy, fg.getMinHours()).stream()
                .map(run -> span(AdvisoryType.FOG, AdvisoryLevel.INFO, run, peak(run, f -> f.getMetrics().visibility(), false), "m"))
                .toList();
    }

    /** Các đoạn giờ liên tiếp (cách nhau đúng 1 giờ) có chỉ số thỏa {@code hit}, dài tối thiểu {@code minHours} giờ. */
    private static List<List<ForecastPoint>> runs(List<ForecastPoint> pts, Predicate<ForecastMetrics> hit, int minHours) {
        return runs(pts, ForecastPoint::getForecastTime, f -> hit.test(f.getMetrics()), minHours);
    }

    /** Các đoạn liên tiếp (mốc cách nhau đúng 1 giờ, {@code items} đã sắp theo thời gian) thỏa {@code hit}, dài tối thiểu {@code minHours}. */
    private static <T> List<List<T>> runs(List<T> items, Function<T, Instant> time, Predicate<T> hit, int minHours) {
        List<List<T>> out = new ArrayList<>();
        List<T> current = null;
        T prev = null;
        for (T f : items) {
            if (hit.test(f)) {
                boolean contiguous = prev != null && current != null
                        && Duration.between(time.apply(prev), time.apply(f)).equals(HOUR);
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
    private static Advisory span(AdvisoryType type, AdvisoryLevel level, List<ForecastPoint> run, double peak, String unit) {
        return new Advisory(type, level, run.get(0).getForecastTime(), run.get(run.size() - 1).getForecastTime().plus(HOUR),
                round1(peak), unit);
    }

    private static double peak(List<ForecastPoint> run, ToDoubleFunction<ForecastPoint> value, boolean max) {
        var stream = run.stream().mapToDouble(value);
        return (max ? stream.max() : stream.min()).orElseThrow();
    }

    private static Advisory advisory(AdvisoryType type, AdvisoryLevel level, DayHit e, String unit) {
        return new Advisory(type, level, e.from(), e.to(), round1(e.peak()), unit);
    }

    private LocalDate localDate(ForecastPoint f) {
        return LocalDate.ofInstant(f.getForecastTime(), zone);
    }

    private static List<ForecastPoint> sorted(List<ForecastPoint> series) {
        return series.stream().filter(f -> f.getForecastTime() != null && f.getMetrics() != null)
                .sorted(Comparator.comparing(ForecastPoint::getForecastTime)).toList();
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

    /** Mức lũ của một ngày và lưu lượng ứng với mức đó. */
    private record DayLevel(FloodLevel level, Double discharge) {

        DayLevel higher(DayLevel other) {
            int cmp = level.compareTo(other.level);
            if (cmp != 0) {
                return cmp > 0 ? this : other;
            }
            return value(discharge) >= value(other.discharge) ? this : other;
        }
    }

}
