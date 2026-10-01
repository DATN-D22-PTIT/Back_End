package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.cache.GeoCache;
import com.weather.service1.client.ExternalPlace;
import com.weather.service1.client.NominatimClient;
import com.weather.service1.client.PhotonClient;
import com.weather.service1.component.AdminLookup;
import com.weather.service1.component.LocalSearchIndex;
import com.weather.service1.component.SpecialZones;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.CacheNames;
import com.weather.service1.constant.SearchCodes;
import com.weather.service1.dto.response.SearchResponse;
import com.weather.service1.mapper.ExternalPlaceMapper;
import com.weather.service1.service.SearchService;
import com.weather.service1.util.GeoMathUtils;
import com.weather.service1.util.SovereigntyUtils;
import com.weather.service1.util.TextUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Tìm kiếm địa điểm: kết quả nội bộ (tỉnh, xã, địa danh) trước, sau đó bổ sung từ Photon (gợi ý) hoặc Nominatim (tìm đầy đủ).
 * Kết quả ngoài luôn qua kiểm tra chủ quyền: bỏ kết quả không thuộc VN / có tên chữ Hán hoặc tên gọi nước ngoài,
 * kết quả nằm trong vùng Hoàng Sa / Trường Sa được thay bằng đặc khu của hệ thống; phụ đề lấy theo tên xã/tỉnh của hệ thống.
 * Giới hạn độ dài chuỗi, số kết quả, khoảng cách coi là trùng và TTL cache theo app.geo.*.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchServiceImpl implements SearchService {

    /** Giá trị tham số source của /geo/search/suggest. */
    private static final String SOURCE_ALL = "all";
    private static final String SOURCE_LOCAL = "local";
    private static final Pattern LONG_DIGITS = Pattern.compile("\\d{7,}|0\\d{2,3}[ .]\\d{3}[ .]\\d{3,4}");

    private final LocalSearchIndex index;
    private final PhotonClient photon;
    private final NominatimClient nominatim;
    private final AdminLookup adminLookup;
    private final SpecialZones zones;
    private final UnitCatalog catalog;
    private final GeoCache cache;
    private final AppProperties props;
    private final ExternalPlaceMapper externalPlaceMapper;

    @Override
    public SearchResponse suggest(String q, Integer limit, Double lat, Double lon, String source) {
        return suggest(q, limit, lat, lon, localOnly(source));
    }

    /** source null / rỗng / "all" -> false, "local" -> true (không phân biệt hoa thường), giá trị khác -> 400 geo.source.invalid. */
    private static boolean localOnly(String source) {
        if (source == null || source.isEmpty() || SOURCE_ALL.equalsIgnoreCase(source)) {
            return false;
        }
        if (SOURCE_LOCAL.equalsIgnoreCase(source)) {
            return true;
        }
        throw AppException.badRequest("geo.source.invalid");
    }

    /**
     * Gợi ý khi gõ. localOnly = true: chỉ chỉ mục nội bộ (vài ms, không cache, không gọi nguồn ngoài) để giao diện
     * hiện kết quả ngay rồi mới bổ sung kết quả Photon.
     */
    private SearchResponse suggest(String q, Integer limit, Double lat, Double lon, boolean localOnly) {
        String query = normalizeQuery(q);
        int max = clamp(limit, props.getGeo().getSuggestDefaultLimit());
        if (query == null) {
            return new SearchResponse(List.of());
        }
        boolean withBias = GeoMathUtils.validLat(lat) && GeoMathUtils.validLon(lon);
        if (localOnly) {
            return new SearchResponse(List.copyOf(index.search(TextUtils.normalize(query), max,
                    withBias ? lat : null, withBias ? lon : null)));
        }
        // Phụ đề có nhóm địa danh đã dịch nên khóa cache gồm ngôn ngữ.
        String key = String.format(Locale.ROOT, "suggest:v3:%s:%s:%d:%s", language(), TextUtils.normalize(query), max,
                withBias ? String.format(Locale.ROOT, "%.1f,%.1f", lat, lon) : "-");
        Optional<SearchResponse> cached = cache.getJson(CacheNames.MAP_SEARCH, key, SearchResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        List<SearchResponse.Item> items = new ArrayList<>(index.search(TextUtils.normalize(query), max,
                withBias ? lat : null, withBias ? lon : null));
        boolean complete = true;
        if (items.size() < max) {
            Optional<List<ExternalPlace>> external = photon.search(query, max, withBias ? lat : null, withBias ? lon : null);
            complete = external.isPresent();
            external.ifPresent(list -> merge(items, list, max));
        }
        SearchResponse result = new SearchResponse(List.copyOf(items));
        cache.putJson(CacheNames.MAP_SEARCH, key, result, complete ? props.getGeo().getSuggestCacheTtl() : props.getGeo().getDegradedCacheTtl());
        return result;
    }

    @Override
    public SearchResponse search(String q, Integer limit) {
        String query = normalizeQuery(q);
        int max = clamp(limit, props.getGeo().getSearchDefaultLimit());
        if (query == null) {
            return new SearchResponse(List.of());
        }
        String key = String.format(Locale.ROOT, "search:v3:%s:%s:%d", language(), TextUtils.normalize(query), max);
        Optional<SearchResponse> cached = cache.getJson(CacheNames.MAP_SEARCH, key, SearchResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        List<SearchResponse.Item> items = new ArrayList<>(index.search(TextUtils.normalize(query), max, null, null));
        boolean complete = true;
        if (items.size() < max) {
            Optional<List<ExternalPlace>> external = nominatim.search(query, max);
            if (external.isEmpty()) {
                external = photon.search(query, max, null, null);
                complete = false;
            }
            external.ifPresent(list -> merge(items, list, max));
        }
        SearchResponse result = new SearchResponse(List.copyOf(items));
        cache.putJson(CacheNames.MAP_SEARCH, key, result, complete ? props.getGeo().getSearchCacheTtl() : props.getGeo().getDegradedCacheTtl());
        return result;
    }

    /** Thêm kết quả ngoài (đã lọc chủ quyền, gắn tên hành chính của hệ thống, bỏ trùng) cho tới khi đủ max. */
    void merge(List<SearchResponse.Item> items, List<ExternalPlace> external, int max) {
        for (ExternalPlace p : external) {
            if (items.size() >= max) {
                return;
            }
            SearchResponse.Item item = toItem(p);
            if (item != null && !isDuplicate(items, item)) {
                items.add(item);
            }
        }
    }

    private SearchResponse.Item toItem(ExternalPlace p) {
        if (!GeoMathUtils.validLat(p.lat()) || !GeoMathUtils.validLon(p.lon())) {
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
        if (!SovereigntyUtils.isClean(p.name()) || !SovereigntyUtils.isClean(p.address()) || isNoisyName(p.name())) {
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
        return externalPlaceMapper.toSearchItem(p, String.join(", ", parts), h.provinceCode(), h.communeCode());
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

    private boolean isDuplicate(List<SearchResponse.Item> items, SearchResponse.Item candidate) {
        String name = TextUtils.normalize(candidate.name());
        // Kết quả ngoài chỉ là tên xã / tỉnh (vd. "Hoàn Kiếm") trùng với đơn vị hành chính của hệ thống.
        if (!SearchCodes.SOURCE_LOCAL.equals(candidate.source())) {
            boolean sameCommune = catalog.commune(candidate.communeCode())
                    .map(c -> name.equals(TextUtils.normalize(c.name())) || name.equals(TextUtils.normalize(c.fullName())))
                    .orElse(false);
            boolean sameProvince = catalog.province(candidate.provinceCode())
                    .map(p -> name.equals(TextUtils.normalize(p.name())) || name.equals(TextUtils.normalize(p.fullName())))
                    .orElse(false);
            if (sameCommune || sameProvince) {
                return true;
            }
        }
        for (SearchResponse.Item existing : items) {
            if (existing.id().equals(candidate.id())) {
                return true;
            }
            if (!TextUtils.normalize(existing.name()).equals(name)) {
                continue;
            }
            boolean near = GeoMathUtils.distanceKm(existing.lat(), existing.lon(), candidate.lat(), candidate.lon())
                    < props.getGeo().getDuplicateDistanceKm();
            boolean sameCommune = candidate.communeCode() != null && candidate.communeCode().equals(existing.communeCode());
            if (near || sameCommune) {
                return true;
            }
        }
        return false;
    }

    private String normalizeQuery(String q) {
        if (q == null) {
            return null;
        }
        String trimmed = q.trim().replaceAll("\\s+", " ");
        int maxLength = props.getGeo().getMaxQueryLength();
        if (trimmed.length() > maxLength) {
            trimmed = trimmed.substring(0, maxLength);
        }
        return TextUtils.normalize(trimmed).length() < props.getGeo().getMinQueryLength() ? null : trimmed;
    }

    private static String language() {
        return LocaleContextHolder.getLocale().getLanguage();
    }

    private int clamp(Integer limit, int def) {
        if (limit == null) {
            return def;
        }
        return Math.max(1, Math.min(props.getGeo().getMaxLimit(), limit));
    }
}
