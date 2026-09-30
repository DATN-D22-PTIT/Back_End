package com.weather.service1.geo.search;

import com.weather.service1.boundary.SpecialZones;
import com.weather.service1.boundary.UnitCatalog;
import com.weather.service1.common.GeoCache;
import com.weather.service1.common.GeoMath;
import com.weather.service1.common.Sovereignty;
import com.weather.service1.common.TextNormalizer;
import com.weather.service1.config.AppProperties;
import com.weather.service1.geo.external.ExternalPlace;
import com.weather.service1.geo.external.NominatimClient;
import com.weather.service1.geo.external.PhotonClient;
import com.weather.service1.geo.reverse.AdminLookup;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Tìm kiếm địa điểm: kết quả nội bộ (tỉnh, xã, địa danh) trước, sau đó bổ sung từ Photon (gợi ý) hoặc Nominatim (tìm đầy đủ).
 * Kết quả ngoài luôn qua kiểm tra chủ quyền: bỏ kết quả không thuộc VN / có tên chữ Hán hoặc tên gọi nước ngoài,
 * kết quả nằm trong vùng Hoàng Sa / Trường Sa được thay bằng đặc khu của hệ thống; phụ đề lấy theo tên xã/tỉnh của hệ thống.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchService {

    public static final int MIN_QUERY_LENGTH = 2;
    private static final Duration DEGRADED_TTL = Duration.ofMinutes(2);
    private static final double DUPLICATE_KM = 1.5;
    private static final java.util.regex.Pattern LONG_DIGITS = java.util.regex.Pattern.compile("\\d{7,}|0\\d{2,3}[ .]\\d{3}[ .]\\d{3,4}");

    private final LocalSearchIndex index;
    private final PhotonClient photon;
    private final NominatimClient nominatim;
    private final AdminLookup adminLookup;
    private final SpecialZones zones;
    private final UnitCatalog catalog;
    private final GeoCache cache;
    private final AppProperties props;

    /** Gợi ý khi gõ: nội bộ + Photon (không gọi Nominatim). */
    public SearchResult suggest(String q, Integer limit, Double lat, Double lon) {
        return suggest(q, limit, lat, lon, false);
    }

    /**
     * Gợi ý khi gõ. localOnly = true: chỉ chỉ mục nội bộ (vài ms, không cache, không gọi nguồn ngoài) để giao diện
     * hiện kết quả ngay rồi mới bổ sung kết quả Photon.
     */
    public SearchResult suggest(String q, Integer limit, Double lat, Double lon, boolean localOnly) {
        String query = normalizeQuery(q);
        int max = clamp(limit, 8);
        if (query == null) {
            return new SearchResult(List.of());
        }
        boolean withBias = GeoMath.validLat(lat) && GeoMath.validLon(lon);
        if (localOnly) {
            return new SearchResult(List.copyOf(index.search(TextNormalizer.normalize(query), max,
                    withBias ? lat : null, withBias ? lon : null)));
        }
        String key = String.format(Locale.ROOT, "suggest:v2:%s:%d:%s", TextNormalizer.normalize(query), max,
                withBias ? String.format(Locale.ROOT, "%.1f,%.1f", lat, lon) : "-");
        Optional<SearchResult> cached = cache.getJson(GeoCache.MAP_SEARCH, key, SearchResult.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        List<SearchItem> items = new ArrayList<>(index.search(TextNormalizer.normalize(query), max,
                withBias ? lat : null, withBias ? lon : null));
        boolean complete = true;
        if (items.size() < max) {
            Optional<List<ExternalPlace>> external = photon.search(query, max, withBias ? lat : null, withBias ? lon : null);
            complete = external.isPresent();
            external.ifPresent(list -> merge(items, list, max));
        }
        SearchResult result = new SearchResult(List.copyOf(items));
        cache.putJson(GeoCache.MAP_SEARCH, key, result, complete ? props.getGeo().getSuggestCacheTtl() : DEGRADED_TTL);
        return result;
    }

    /** Tìm đầy đủ (khi người dùng nhấn Enter): nội bộ + Nominatim (1 req/s), Nominatim không dùng được thì Photon. Cache 7 ngày. */
    public SearchResult search(String q, Integer limit) {
        String query = normalizeQuery(q);
        int max = clamp(limit, 10);
        if (query == null) {
            return new SearchResult(List.of());
        }
        String key = String.format(Locale.ROOT, "search:v2:%s:%d", TextNormalizer.normalize(query), max);
        Optional<SearchResult> cached = cache.getJson(GeoCache.MAP_SEARCH, key, SearchResult.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        List<SearchItem> items = new ArrayList<>(index.search(TextNormalizer.normalize(query), max, null, null));
        boolean complete = true;
        if (items.size() < max) {
            Optional<List<ExternalPlace>> external = nominatim.search(query, max);
            if (external.isEmpty()) {
                external = photon.search(query, max, null, null);
                complete = false;
            }
            external.ifPresent(list -> merge(items, list, max));
        }
        SearchResult result = new SearchResult(List.copyOf(items));
        cache.putJson(GeoCache.MAP_SEARCH, key, result, complete ? props.getGeo().getSearchCacheTtl() : DEGRADED_TTL);
        return result;
    }

    /** Thêm kết quả ngoài (đã lọc chủ quyền, gắn tên hành chính của hệ thống, bỏ trùng) cho tới khi đủ max. */
    void merge(List<SearchItem> items, List<ExternalPlace> external, int max) {
        for (ExternalPlace p : external) {
            if (items.size() >= max) {
                return;
            }
            SearchItem item = toItem(p);
            if (item != null && !isDuplicate(items, item)) {
                items.add(item);
            }
        }
    }

    private SearchItem toItem(ExternalPlace p) {
        if (!GeoMath.validLat(p.lat()) || !GeoMath.validLon(p.lon())) {
            return null;
        }
        Optional<SpecialZones.Zone> zone = zones.find(p.lon(), p.lat());
        if (zone.isPresent()) {
            // Không dùng tên/nhãn của nguồn ngoài trong vùng Hoàng Sa / Trường Sa.
            return index.commune(zone.get().communeCode()).orElse(null);
        }
        if (p.admin() || !"vn".equals(p.countryCode())) {
            return null;
        }
        if (!Sovereignty.isClean(p.name()) || !Sovereignty.isClean(p.address()) || isNoisyName(p.name())) {
            return null;
        }
        Optional<AdminLookup.Hit> hit;
        try {
            hit = adminLookup.locate(p.lon(), p.lat());
        } catch (RuntimeException e) {
            log.warn("PIP lỗi cho kết quả ngoài {}: {}", p.id(), e.getMessage());
            return null;
        }
        if (hit.isEmpty()) {
            return null;
        }
        AdminLookup.Hit h = hit.get();
        List<String> parts = new ArrayList<>();
        if (p.address() != null) {
            parts.add(p.address());
        }
        catalog.commune(h.communeCode()).ifPresent(c -> parts.add(c.fullName()));
        String provinceLabel = catalog.provinceLabel(h.provinceCode());
        if (provinceLabel != null) {
            parts.add(provinceLabel);
        }
        return new SearchItem(p.id(), p.kind(), p.name(), String.join(", ", parts), p.lat(), p.lon(), p.bbox(),
                h.provinceCode(), h.communeCode(), p.source());
    }

    /**
     * Tên POI "rác" của OSM: chứa số điện thoại / chuỗi số dài, hoặc ghép nhiều đoạn bằng gạch nối
     * (vd. "QA-Hải Sản Bến Súc-DT744- Chợ- Thanh Tuyền-...-0944671959").
     */
    static boolean isNoisyName(String name) {
        if (name == null) {
            return true;
        }
        if (LONG_DIGITS.matcher(name).find()) {
            return true;
        }
        return name.split("\\s*-\\s*", -1).length > 3 || name.length() > 90;
    }

    private boolean isDuplicate(List<SearchItem> items, SearchItem candidate) {
        String name = TextNormalizer.normalize(candidate.name());
        // Kết quả ngoài chỉ là tên xã / tỉnh (vd. "Hoàn Kiếm") trùng với đơn vị hành chính của hệ thống.
        if (!"LOCAL".equals(candidate.source())) {
            boolean sameCommune = catalog.commune(candidate.communeCode())
                    .map(c -> name.equals(TextNormalizer.normalize(c.name())) || name.equals(TextNormalizer.normalize(c.fullName())))
                    .orElse(false);
            boolean sameProvince = catalog.province(candidate.provinceCode())
                    .map(p -> name.equals(TextNormalizer.normalize(p.name())) || name.equals(TextNormalizer.normalize(p.fullName())))
                    .orElse(false);
            if (sameCommune || sameProvince) {
                return true;
            }
        }
        for (SearchItem existing : items) {
            if (existing.id().equals(candidate.id())) {
                return true;
            }
            if (!TextNormalizer.normalize(existing.name()).equals(name)) {
                continue;
            }
            boolean near = GeoMath.distanceKm(existing.lat(), existing.lon(), candidate.lat(), candidate.lon()) < DUPLICATE_KM;
            boolean sameCommune = candidate.communeCode() != null && candidate.communeCode().equals(existing.communeCode());
            if (near || sameCommune) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeQuery(String q) {
        if (q == null) {
            return null;
        }
        String trimmed = q.trim().replaceAll("\\s+", " ");
        if (trimmed.length() > 200) {
            trimmed = trimmed.substring(0, 200);
        }
        return TextNormalizer.normalize(trimmed).length() < MIN_QUERY_LENGTH ? null : trimmed;
    }

    private static int clamp(Integer limit, int def) {
        if (limit == null) {
            return def;
        }
        return Math.max(1, Math.min(20, limit));
    }

    public record SearchResult(List<SearchItem> items) {
    }
}
