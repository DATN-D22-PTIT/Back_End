package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.commons.i18n.Messages;
import com.weather.service1.cache.GeoCache;
import com.weather.service1.client.ForecastServiceClient;
import com.weather.service1.component.AdvisoryRules;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.CacheNames;
import com.weather.service1.dto.response.AdvisoryItemResponse;
import com.weather.service1.dto.response.AdvisoryListResponse;
import com.weather.service1.dto.response.RegionAdvisoryResponse;
import com.weather.service1.mapper.AdvisoryMapper;
import com.weather.service1.mapper.ForecastPointMapper;
import com.weather.service1.model.Advisory;
import com.weather.service1.model.AdvisorySnapshot;
import com.weather.service1.model.CommuteOutlook;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.DailyOutlook;
import com.weather.service1.model.ForecastPoint;
import com.weather.service1.model.ForecastSeries;
import com.weather.service1.model.UserPreference;
import com.weather.service1.repository.UserPreferenceRepository;
import com.weather.service1.service.AdvisoryService;
import com.weather.service1.service.FloodService;
import com.weather.service1.service.MarineService;
import com.weather.service1.service.StormService;
import com.weather.service1.util.CommuteWindowUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cảnh báo / gợi ý 48 giờ tới từ dự báo theo giờ của service2 (chủ của hourly_forecasts; service1 không ghi collection này)
 * theo {@link AdvisoryRules}. Job ({@link #runRefreshJob()}) gọi service2 lần lượt cho 34 tỉnh, giữ chuỗi dự báo của từng tỉnh
 * ở Hazelcast advisories ("series:&lt;mã&gt;", app.advisory.forecast-service.series-ttl; tỉnh lỗi giữ chuỗi trước), rồi đánh giá
 * lại danh sách 34 tỉnh ("snapshot:all", chưa dịch, app.advisory.cache-ttl). Một tỉnh (kèm mưa giờ đi làm) dùng chuỗi đã cache,
 * thiếu thì gọi service2 ngay cho tỉnh đó. Ngoài dự báo theo giờ, mỗi lần đánh giá còn đọc MongoDB: biển động (điểm ngoài khơi
 * của {@link MarineService}), bão ({@link StormService}), lũ sông ({@link FloodService}); nguồn nào lỗi thì bỏ qua nguồn đó.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdvisoryServiceImpl implements AdvisoryService {

    static final String KEY_ALL = "snapshot:all";
    static final String KEY_SERIES = "series:";

    /** level giảm dần, rồi from, mã tỉnh, loại. */
    private static final Comparator<Located> LIST_ORDER = Comparator
            .comparing((Located l) -> l.advisory().level(), Comparator.reverseOrder())
            .thenComparing(l -> l.advisory().from())
            .thenComparing(l -> l.province().code())
            .thenComparing(l -> l.advisory().type());

    private final ForecastServiceClient forecastClient;
    private final ForecastPointMapper pointMapper;
    private final UserPreferenceRepository preferenceRepository;
    private final AdvisoryRules rules;
    private final UnitCatalog catalog;
    private final GeoCache cache;
    private final Messages messages;
    private final AdvisoryMapper advisoryMapper;
    private final AppProperties props;
    private final MarineService marineService;
    private final StormService stormService;
    private final FloodService floodService;

    private final AtomicBoolean running = new AtomicBoolean();

    @Override
    public AdvisoryListResponse all() {
        AdvisorySnapshot s = snapshot();
        Instant now = Instant.now();
        List<Located> active = new ArrayList<>();
        for (UnitCatalog.ProvinceInfo p : catalog.provinces()) {
            for (Advisory a : s.regions().getOrDefault(p.code(), List.of())) {
                if (a.to().isAfter(now)) {
                    active.add(new Located(p, a));
                }
            }
        }
        active.sort(LIST_ORDER);
        return advisoryMapper.toList(s.issuedAt(), props.getAdvisory().getHorizonHours(),
                active.stream().map(l -> item(l.province(), l.advisory())).toList());
    }

    @Override
    public RegionAdvisoryResponse region(String regionCode, String commute, String userId) {
        String code = regionCode == null ? "" : regionCode.trim();
        UnitCatalog.ProvinceInfo p = catalog.province(code)
                .orElseThrow(() -> AppException.notFound("boundary.province.notFound", code));
        List<CommuteWindow> windows = commuteWindows(commute, userId);
        Instant now = Instant.now();
        Optional<ForecastSeries> cached = cachedSeries(p.code()).or(() -> fetch(p.code()));
        List<ForecastPoint> series = cached.map(s -> window(s, now)).orElse(List.of());
        List<Advisory> all = new ArrayList<>(rules.evaluate(series, now));
        all.addAll(hazards(now).getOrDefault(p.code(), List.of()));
        List<AdvisoryItemResponse> items = rules.finish(all, now).stream().map(a -> item(p, a)).toList();
        List<RegionAdvisoryResponse.Commute> outlook = rules.commute(series, windows, now).stream()
                .map(c -> advisoryMapper.toCommute(c, commuteMessage(c))).toList();
        return advisoryMapper.toRegion(p.code(), p.name(), cached.map(ForecastSeries::issuedAt).orElse(null), items, outlook);
    }

    @Override
    public Map<String, List<AdvisoryItemResponse>> activeByRegion() {
        AdvisorySnapshot s = snapshot();
        Instant now = Instant.now();
        Map<String, List<AdvisoryItemResponse>> out = new LinkedHashMap<>();
        s.regions().forEach((code, list) -> catalog.province(code).ifPresent(p -> {
            List<AdvisoryItemResponse> items = list.stream().filter(a -> a.to().isAfter(now)).map(a -> item(p, a)).toList();
            if (!items.isEmpty()) {
                out.put(code, items);
            }
        }));
        return out;
    }

    @Override
    public Map<String, List<Advisory>> activeAdvisories() {
        AdvisorySnapshot s = snapshot();
        Instant now = Instant.now();
        Map<String, List<Advisory>> out = new LinkedHashMap<>();
        s.regions().forEach((code, list) -> {
            List<Advisory> active = rules.finish(list, now);
            if (!active.isEmpty()) {
                out.put(code, active);
            }
        });
        return out;
    }

    @Override
    public List<CommuteOutlook> commuteOutlook(String regionCode, List<CommuteWindow> windows) {
        Instant now = Instant.now();
        return cachedSeries(regionCode).map(s -> rules.commute(window(s, now), windows, now)).orElse(List.of());
    }

    @Override
    public Optional<DailyOutlook> dailyOutlook(String regionCode, LocalDate date) {
        Optional<ForecastSeries> series = cachedSeries(regionCode).or(() -> fetch(regionCode));
        if (series.isEmpty()) {
            return Optional.empty();
        }
        List<Advisory> advisories = activeAdvisories().getOrDefault(regionCode, List.of());
        return rules.daily(regionCode, series.get().points(), date, advisories);
    }

    @Override
    public List<CommuteWindow> validateWindows(List<CommuteWindow> windows) {
        int max = Math.max(1, props.getAdvisory().getCommute().getMaxWindows());
        if (windows == null || windows.isEmpty() || windows.size() > max) {
            throw invalidCommute();
        }
        List<CommuteWindow> out = new ArrayList<>();
        for (CommuteWindow w : windows) {
            CommuteWindow trimmed = w == null ? null : new CommuteWindow(trim(w.start()), trim(w.end()));
            if (!CommuteWindowUtils.isValid(trimmed)) {
                throw invalidCommute();
            }
            out.add(trimmed);
        }
        // "HH:mm" sắp theo chuỗi cũng là theo giờ.
        out.sort(Comparator.comparing(CommuteWindow::start).thenComparing(CommuteWindow::end));
        return List.copyOf(out);
    }

    @Override
    public List<CommuteWindow> defaultWindows() {
        List<CommuteWindow> out = new ArrayList<>();
        for (String spec : props.getAdvisory().getCommute().getWindows()) {
            try {
                CommuteWindowUtils.parse(spec).stream().filter(CommuteWindowUtils::isValid).forEach(out::add);
            } catch (IllegalArgumentException e) {
                log.warn("Bỏ qua app.advisory.commute.windows sai định dạng: {}", spec);
            }
        }
        return List.copyOf(out);
    }

    @Override
    public void refresh() {
        try {
            rebuild();
        } catch (RuntimeException e) {
            log.warn("Không đánh giá lại được cảnh báo: {}", e.toString());
        }
    }

    @Override
    public int runRefreshJob() {
        if (!running.compareAndSet(false, true)) {
            return -1;
        }
        try {
            long delay = props.getAdvisory().getForecastService().getRequestDelay().toMillis();
            int ok = 0;
            int failed = 0;
            boolean first = true;
            for (UnitCatalog.ProvinceInfo p : catalog.provinces()) {
                if (!first && delay > 0) {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                first = false;
                if (fetch(p.code()).isPresent()) {
                    ok++;
                } else {
                    failed++;
                }
            }
            refresh();
            if (failed > 0) {
                log.warn("Làm mới cảnh báo: {} tỉnh lấy được dự báo từ service2, {} tỉnh lỗi (giữ dữ liệu trước)", ok, failed);
            } else {
                log.info("Làm mới cảnh báo: {} tỉnh lấy được dự báo từ service2", ok);
            }
            return ok;
        } catch (RuntimeException e) {
            log.warn("Job làm mới cảnh báo lỗi: {}", e.toString());
            return 0;
        } finally {
            running.set(false);
        }
    }

    /**
     * Gọi service2 cho một tỉnh (horizon-hours + 1 mốc từ giờ hiện tại: mốc mưa cuối khung là tổng của giờ cuối), ghép các giờ đã
     * qua của hôm nay từ chuỗi trước (service2 chỉ trả từ giờ hiện tại, luật theo ngày cần đủ ngày), ghi cache. Lỗi / không có
     * mốc nào -> ghi log, giữ nguyên chuỗi trước, trả empty.
     */
    private Optional<ForecastSeries> fetch(String code) {
        Instant now = Instant.now();
        ForecastSeries previous = cachedSeries(code).orElse(null);
        try {
            ForecastServiceClient.HourlyForecast f =
                    forecastClient.hourly(code, Math.max(1, props.getAdvisory().getHorizonHours()) + 1);
            List<ForecastPoint> fresh = f.items().stream().map(i -> pointMapper.toPoint(code, f.generatedAt(), i))
                    .sorted(Comparator.comparing(ForecastPoint::getForecastTime)).toList();
            if (fresh.isEmpty()) {
                throw new IllegalStateException("service2 không trả mốc giờ nào");
            }
            Instant firstNew = fresh.get(0).getForecastTime();
            Instant todayStart = todayStart(now);
            List<ForecastPoint> points = new ArrayList<>();
            if (previous != null) {
                previous.points().stream()
                        .filter(pt -> pt.getForecastTime() != null && !pt.getForecastTime().isBefore(todayStart)
                                && pt.getForecastTime().isBefore(firstNew))
                        .forEach(points::add);
            }
            points.addAll(fresh);
            ForecastSeries s = new ForecastSeries(code, f.generatedAt(), now, f.stale(), points);
            cache.putJson(CacheNames.ADVISORIES, KEY_SERIES + code, s, props.getAdvisory().getForecastService().getSeriesTtl());
            if (f.stale()) {
                log.warn("service2 trả dự báo cũ (stale) cho {} (generatedAt {})", code, f.generatedAt());
            }
            return Optional.of(s);
        } catch (RuntimeException e) {
            log.warn("Không lấy được dự báo theo giờ của {} từ service2, giữ bản trước ({}): {}", code,
                    previous == null ? "chưa có" : previous.fetchedAt(), e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<ForecastSeries> cachedSeries(String code) {
        return cache.getJson(CacheNames.ADVISORIES, KEY_SERIES + code, ForecastSeries.class);
    }

    private Instant todayStart(Instant now) {
        ZoneId zone = ZoneId.of(props.getWeather().getTimezone());
        return LocalDate.ofInstant(now, zone).atStartOfDay(zone).toInstant();
    }

    private AdvisorySnapshot snapshot() {
        return cache.getJson(CacheNames.ADVISORIES, KEY_ALL, AdvisorySnapshot.class).orElseGet(this::rebuild);
    }

    /** Đánh giá 34 tỉnh từ chuỗi đã cache + biển động / bão / lũ (chỉ giữ tỉnh có cảnh báo) rồi ghi cache, kể cả khi chưa có dữ liệu. */
    private AdvisorySnapshot rebuild() {
        Instant now = Instant.now();
        List<String> codes = catalog.provinces().stream().map(UnitCatalog.ProvinceInfo::code).toList();
        Map<String, List<Advisory>> regions = new LinkedHashMap<>();
        Instant issuedAt = null;
        Map<String, List<ForecastPoint>> series = load(codes, now);
        Map<String, List<Advisory>> hazards = hazards(now);
        for (String code : codes) {
            List<ForecastPoint> points = series.get(code);
            List<Advisory> all = new ArrayList<>(points == null ? List.of() : rules.evaluate(points, now));
            all.addAll(hazards.getOrDefault(code, List.of()));
            List<Advisory> advisories = rules.finish(all, now);
            if (!advisories.isEmpty()) {
                regions.put(code, advisories);
            }
            Instant issued = points == null ? null : points.get(0).getIssuedAt();
            if (issued != null && (issuedAt == null || issued.isAfter(issuedAt))) {
                issuedAt = issued;
            }
        }
        AdvisorySnapshot s = new AdvisorySnapshot(issuedAt, regions);
        cache.putJson(CacheNames.ADVISORIES, KEY_ALL, s, props.getAdvisory().getCacheTtl());
        return s;
    }

    /**
     * Cảnh báo không lấy từ dự báo theo giờ của service2, theo mã tỉnh: biển động (giờ trong khung horizon-hours của điểm ngoài
     * khơi), bão, lũ sông. Nguồn lỗi -> ghi log, bỏ qua.
     */
    private Map<String, List<Advisory>> hazards(Instant now) {
        Map<String, List<Advisory>> out = new HashMap<>();
        Instant hourStart = now.truncatedTo(ChronoUnit.HOURS);
        try {
            marineService.coastalHours(hourStart, hourStart.plus(Math.max(1, props.getAdvisory().getHorizonHours()), ChronoUnit.HOURS))
                    .forEach((code, hours) -> add(out, code, rules.roughSea(hours, now)));
        } catch (RuntimeException e) {
            log.warn("Không đánh giá được cảnh báo biển động: {}", e.toString());
        }
        try {
            rules.storms(stormService.activeStorms(), now).forEach((code, list) -> add(out, code, list));
        } catch (RuntimeException e) {
            log.warn("Không đánh giá được cảnh báo bão: {}", e.toString());
        }
        try {
            rules.floods(floodService.outlook(), now).forEach((code, list) -> add(out, code, list));
        } catch (RuntimeException e) {
            log.warn("Không đánh giá được cảnh báo lũ: {}", e.toString());
        }
        return out;
    }

    private static void add(Map<String, List<Advisory>> out, String code, List<Advisory> advisories) {
        if (!advisories.isEmpty()) {
            out.computeIfAbsent(code, k -> new ArrayList<>()).addAll(advisories);
        }
    }

    /**
     * Chuỗi đã cache của từng tỉnh (tỉnh chưa có bỏ qua), các giờ từ 00:00 hôm nay (luật theo ngày cần cả các giờ đã qua) tới
     * hết khung horizon-hours (mốc mưa cuối khung là tổng của giờ cuối).
     */
    private Map<String, List<ForecastPoint>> load(Collection<String> codes, Instant now) {
        Map<String, List<ForecastPoint>> out = new LinkedHashMap<>();
        for (String code : codes) {
            cachedSeries(code).map(s -> window(s, now)).filter(l -> !l.isEmpty()).ifPresent(l -> out.put(code, l));
        }
        return out;
    }

    private List<ForecastPoint> window(ForecastSeries s, Instant now) {
        Instant from = todayStart(now);
        Instant to = now.truncatedTo(ChronoUnit.HOURS).plus(Math.max(1, props.getAdvisory().getHorizonHours()) + 1L, ChronoUnit.HOURS);
        return s.points().stream().filter(f -> f.getForecastTime() != null && f.getMetrics() != null
                && !f.getForecastTime().isBefore(from) && f.getForecastTime().isBefore(to)).toList();
    }

    /** Tham số commute > khung đã lưu của người dùng > khung mặc định. */
    private List<CommuteWindow> commuteWindows(String commute, String userId) {
        if (commute != null && !commute.isBlank()) {
            try {
                return validateWindows(CommuteWindowUtils.parse(commute));
            } catch (IllegalArgumentException e) {
                throw invalidCommute();
            }
        }
        String uid = trim(userId);
        if (uid != null && !uid.isEmpty()) {
            try {
                List<CommuteWindow> saved = preferenceRepository.findFavoritesById(uid)
                        .map(UserPreference::getCommuteWindows).orElse(null);
                if (saved != null && !saved.isEmpty() && saved.stream().allMatch(CommuteWindowUtils::isValid)) {
                    return saved;
                }
            } catch (RuntimeException e) {
                log.warn("Không đọc được khung giờ đi làm của người dùng {}, dùng khung mặc định: {}", uid, e.getMessage());
            }
        }
        return defaultWindows();
    }

    private AdvisoryItemResponse item(UnitCatalog.ProvinceInfo p, Advisory a) {
        return advisoryMapper.toItem(p.code(), p.name(), a, messages.get(a.type().titleKey(a.level()), a.peakValue()));
    }

    /** {0} = khung giờ "07:00–09:00", {1} = % khả năng mưa (không có -> 0), {2} = lượng mưa mm. */
    private String commuteMessage(CommuteOutlook c) {
        double probability = c.maxPrecipitationProbability() == null ? 0 : c.maxPrecipitationProbability();
        return messages.get(c.verdict().messageKey(), CommuteWindowUtils.label(new CommuteWindow(c.start(), c.end())),
                probability, c.precipitationSum());
    }

    private AppException invalidCommute() {
        return AppException.badRequest("advisory.commute.invalid", Math.max(1, props.getAdvisory().getCommute().getMaxWindows()));
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }

    /** Cảnh báo kèm tỉnh (để sắp danh sách 34 tỉnh). */
    private record Located(UnitCatalog.ProvinceInfo province, Advisory advisory) {
    }
}
