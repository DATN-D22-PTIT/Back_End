package com.weather.service1.component;

import com.weather.service1.config.AppProperties;
import com.weather.service1.model.Advisory;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.AdvisoryType;
import com.weather.service1.model.CommuteOutlook;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.DailyOutlook;
import com.weather.service1.model.FloodLevel;
import com.weather.service1.model.FloodOutlook;
import com.weather.service1.model.ForecastMetrics;
import com.weather.service1.model.ForecastPoint;
import com.weather.service1.model.MarineForecast;
import com.weather.service1.model.RiverDischarge;
import com.weather.service1.model.TropicalCyclone;
import com.weather.service1.util.BeaufortUtils;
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
 * ngưỡng ở app.advisory.*, giờ địa phương theo app.weather.timezone). Mọi ngưỡng / tên gọi trích nguồn ở
 * docs/tieu-chuan-khi-tuong.md, không có nguồn thì không cảnh báo:
 * <ul>
 *   <li>nắng nóng (HEAT, WARNING): nhiệt độ cao nhất ngày vượt quá 35 °C (QĐ 18/2021/QĐ-TTg Điều 5 khoản 21);</li>
 *   <li>rét hại (COLD_SEVERE, WARNING): nhiệt độ trung bình ngày dưới 13 °C (khoản 18); chỉ tính ngày đủ
 *       app.advisory.cold.min-hours giờ;</li>
 *   <li>mưa to: tổng lượng mưa trên 50 mm trong 24 giờ trượt bất kỳ (HEAVY_RAIN WARNING), mưa rất to: trên 100 mm (DANGER)
 *       (khoản 17);</li>
 *   <li>gió mạnh: tốc độ gió từ cấp 6 Beaufort (bảng Met Office) trong &ge; 1 giờ (STRONG_WIND WARNING), từ cấp 8 (DANGER);
 *       không phải cảnh báo chính thức trên đất liền (QĐ 18/2021 chỉ định nghĩa gió mạnh trên biển);</li>
 *   <li>sương mù (FOG, INFO): tầm nhìn dưới 1000 m trong &ge; 1 giờ (WMO International Cloud Atlas).</li>
 * </ul>
 * Không cảnh báo nồm ẩm, dông sét, sương muối (chưa có ngưỡng chính thức).
 * <p>Ngoài chuỗi dự báo của tỉnh: sóng lớn ({@link #roughSea}, điểm ngoài khơi của tỉnh ven biển), bão ({@link #storms}, theo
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
        out.addAll(fog(upcoming));
        return finish(out, now);
    }

    /** Chỉ giữ cảnh báo chưa kết thúc (to &gt; now), sắp theo level giảm dần rồi from, loại. */
    public List<Advisory> finish(Collection<Advisory> advisories, Instant now) {
        return advisories.stream().filter(a -> a.to().isAfter(now)).sorted(ORDER).toList();
    }

    /**
     * Sóng lớn (ROUGH_SEA) của một tỉnh ven biển theo các giờ dự báo của điểm ngoài khơi (COAST): các giờ trong khung
     * horizon-hours có sóng &ge; app.marine.warning-height ("sóng lớn": từ 2 m, QĐ 18/2021/QĐ-TTg Điều 5 khoản 13) liên
     * tiếp &ge; app.advisory.rough-sea.min-hours giờ; DANGER khi có giờ &gt; danger-height (WMO mã 3700: từ mã 6 trở lên).
     * peakValue = sóng lớn nhất (m).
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
            AdvisoryLevel level = peak > marine.getDangerHeight() ? AdvisoryLevel.DANGER : AdvisoryLevel.WARNING;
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
                out.add(new CommuteOutlook(day, date, w.start(), w.end(), maxProbability, sum));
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

    // ---------------------------------------------------------------- luật theo ngày

    private List<Advisory> heat(Collection<LocalDate> days, Map<LocalDate, List<ForecastPoint>> byDay) {
        AppProperties.Heat h = props.getHeat();
        List<DayHit> hits = new ArrayList<>();
        for (LocalDate d : days) {
            List<ForecastPoint> hot = byDay.getOrDefault(d, List.of()).stream()
                    .filter(f -> f.getMetrics().temp() != null && f.getMetrics().temp() > h.getThreshold()).toList();
            if (!hot.isEmpty()) {
                double max = hot.stream().mapToDouble(f -> f.getMetrics().temp()).max().orElseThrow();
                hits.add(new DayHit(d, hot.get(0).getForecastTime(), hot.get(hot.size() - 1).getForecastTime().plus(HOUR), max));
            }
        }
        return merge(hits, Math::max).stream().map(e -> advisory(AdvisoryType.HEAT, AdvisoryLevel.WARNING, e, "°C")).toList();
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
            if (mean < c.getThreshold()) {
                hits.add(new DayHit(d, d.atStartOfDay(zone).toInstant(), d.plusDays(1).atStartOfDay(zone).toInstant(), mean));
            }
        }
        return merge(hits, Math::min).stream()
                .map(e -> advisory(AdvisoryType.COLD_SEVERE, AdvisoryLevel.WARNING, e, "°C")).toList();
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
            if (sums[i] > r.getWarning()) {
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
                if (sums[k] > r.getWarning()) {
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
            out.add(new Advisory(AdvisoryType.HEAVY_RAIN, peak > r.getDanger() ? AdvisoryLevel.DANGER : AdvisoryLevel.WARNING,
                    pts.get(a).getForecastTime().minus(HOUR), pts.get(b).getForecastTime(), peak, "mm"));
        }
        return out;
    }

    /** Gió mạnh theo cấp Beaufort của tốc độ gió (không tính gió giật); peakValue = tốc độ gió lớn nhất (km/h). */
    private List<Advisory> strongWind(List<ForecastPoint> pts) {
        AppProperties.StrongWind w = props.getStrongWind();
        Predicate<ForecastMetrics> windy = m -> m.windSpeed() != null && BeaufortUtils.forceFromKmh(m.windSpeed()) >= w.getWarningForce();
        List<Advisory> out = new ArrayList<>();
        for (List<ForecastPoint> run : runs(pts, windy, w.getMinHours())) {
            double peak = peak(run, f -> f.getMetrics().windSpeed(), true);
            AdvisoryLevel level = BeaufortUtils.forceFromKmh(peak) >= w.getDangerForce() ? AdvisoryLevel.DANGER : AdvisoryLevel.WARNING;
            out.add(span(AdvisoryType.STRONG_WIND, level, run, peak, "km/h"));
        }
        return out;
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
