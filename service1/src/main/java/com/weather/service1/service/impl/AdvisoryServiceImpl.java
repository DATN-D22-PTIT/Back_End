package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.commons.i18n.Messages;
import com.weather.service1.cache.GeoCache;
import com.weather.service1.component.AdvisoryRules;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.CacheNames;
import com.weather.service1.constant.MongoCollections;
import com.weather.service1.dto.response.AdvisoryItemResponse;
import com.weather.service1.dto.response.AdvisoryListResponse;
import com.weather.service1.dto.response.RegionAdvisoryResponse;
import com.weather.service1.mapper.AdvisoryMapper;
import com.weather.service1.model.Advisory;
import com.weather.service1.model.AdvisorySnapshot;
import com.weather.service1.model.CommuteOutlook;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.HourlyForecast;
import com.weather.service1.model.UserPreference;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.repository.HourlyForecastRepository;
import com.weather.service1.repository.UserPreferenceRepository;
import com.weather.service1.service.AdvisoryService;
import com.weather.service1.util.CommuteWindowUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cảnh báo / gợi ý 48 giờ tới từ lượt phát hành mới nhất của mỗi tỉnh trong hourly_forecasts (nguồn Open-Meteo) theo
 * {@link AdvisoryRules}. Danh sách 34 tỉnh được đánh giá một lần rồi giữ (chưa dịch) ở Hazelcast advisories
 * (app.advisory.cache-ttl), mỗi request chỉ lọc cảnh báo đã kết thúc và dịch tiêu đề. Một tỉnh (kèm mưa giờ đi làm) đọc thẳng
 * MongoDB (index ix_hourly_latest).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdvisoryServiceImpl implements AdvisoryService {

    static final String KEY_ALL = "snapshot:all";

    /** level giảm dần, rồi from, mã tỉnh, loại. */
    private static final Comparator<Located> LIST_ORDER = Comparator
            .comparing((Located l) -> l.advisory().level(), Comparator.reverseOrder())
            .thenComparing(l -> l.advisory().from())
            .thenComparing(l -> l.province().code())
            .thenComparing(l -> l.advisory().type());

    private final HourlyForecastRepository forecastRepository;
    private final UserPreferenceRepository preferenceRepository;
    private final AdvisoryRules rules;
    private final UnitCatalog catalog;
    private final GeoCache cache;
    private final Messages messages;
    private final AdvisoryMapper advisoryMapper;
    private final AppProperties props;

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
        List<HourlyForecast> series = load(List.of(p.code()), now).getOrDefault(p.code(), List.of());
        List<AdvisoryItemResponse> items = rules.evaluate(series, now).stream().map(a -> item(p, a)).toList();
        List<RegionAdvisoryResponse.Commute> outlook = rules.commute(series, windows, now).stream()
                .map(c -> advisoryMapper.toCommute(c, commuteMessage(c))).toList();
        return advisoryMapper.toRegion(p.code(), p.name(), series.isEmpty() ? null : series.get(0).getIssuedAt(), items, outlook);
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
            log.warn("Không đánh giá lại được cảnh báo từ {}: {}", MongoCollections.HOURLY_FORECASTS, e.toString());
        }
    }

    private AdvisorySnapshot snapshot() {
        return cache.getJson(CacheNames.ADVISORIES, KEY_ALL, AdvisorySnapshot.class).orElseGet(this::rebuild);
    }

    /** Đánh giá 34 tỉnh (chỉ giữ tỉnh có cảnh báo) rồi ghi cache, kể cả khi chưa có dữ liệu (tránh đọc DB mỗi request). */
    private AdvisorySnapshot rebuild() {
        Instant now = Instant.now();
        List<String> codes = catalog.provinces().stream().map(UnitCatalog.ProvinceInfo::code).toList();
        Map<String, List<Advisory>> regions = new LinkedHashMap<>();
        Instant issuedAt = null;
        for (Map.Entry<String, List<HourlyForecast>> e : load(codes, now).entrySet()) {
            List<Advisory> advisories = rules.evaluate(e.getValue(), now);
            if (!advisories.isEmpty()) {
                regions.put(e.getKey(), advisories);
            }
            Instant issued = e.getValue().get(0).getIssuedAt();
            if (issued != null && (issuedAt == null || issued.isAfter(issuedAt))) {
                issuedAt = issued;
            }
        }
        AdvisorySnapshot s = new AdvisorySnapshot(issuedAt, regions);
        cache.putJson(CacheNames.ADVISORIES, KEY_ALL, s, props.getAdvisory().getCacheTtl());
        return s;
    }

    /**
     * Lượt phát hành mới nhất của từng tỉnh, các giờ từ 00:00 hôm nay (luật theo ngày cần cả các giờ đã qua) tới hết khung
     * horizon-hours (mốc mưa cuối khung là tổng của giờ cuối).
     */
    private Map<String, List<HourlyForecast>> load(Collection<String> codes, Instant now) {
        ZoneId zone = ZoneId.of(props.getWeather().getTimezone());
        Instant from = LocalDate.ofInstant(now, zone).atStartOfDay(zone).toInstant();
        Instant to = now.truncatedTo(ChronoUnit.HOURS).plus(Math.max(1, props.getAdvisory().getHorizonHours()) + 1L, ChronoUnit.HOURS);
        Map<String, List<HourlyForecast>> out = new LinkedHashMap<>();
        for (HourlyForecast f : forecastRepository.findLatestIssuance(HourlyForecast.SOURCE_EXTERNAL_API,
                WeatherDataSource.OPEN_METEO, codes, from, to)) {
            out.computeIfAbsent(f.getRegionCode(), k -> new ArrayList<>()).add(f);
        }
        return out;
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
