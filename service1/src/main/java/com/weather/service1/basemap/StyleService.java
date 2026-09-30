package com.weather.service1.basemap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.commons.exception.AppException;
import com.weather.service1.boundary.SpecialZones;
import com.weather.service1.common.GeoCache;
import com.weather.service1.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Style basemap OpenFreeMap đã vá (xem {@link StylePatcher}). Cache 24h (Hazelcast map "boundaries", khóa "style:&lt;theme&gt;",
 * kèm bản trong bộ nhớ). Upstream lỗi: trả bản tốt gần nhất, không có thì trả style dự phòng đóng gói (classpath:basemap/).
 */
@Slf4j
@Service
public class StyleService {

    public static final String LIGHT = "light";
    public static final String DARK = "dark";
    private static final Duration RETRY_AFTER_FAILURE = Duration.ofMinutes(5);

    private final RestClient http;
    private final ObjectMapper mapper;
    private final StylePatcher patcher;
    private final SpecialZones zones;
    private final GeoCache cache;
    private final AppProperties.Basemap props;
    private final Map<String, CachedStyle> memory = new ConcurrentHashMap<>();
    private final Map<String, Long> retryAt = new ConcurrentHashMap<>();
    private final Map<String, String> fallback = new ConcurrentHashMap<>();
    private final Map<String, Object> fetchLocks = new ConcurrentHashMap<>();

    public StyleService(@Qualifier("basemapRestClient") RestClient http, ObjectMapper mapper, StylePatcher patcher,
                        SpecialZones zones, GeoCache cache, AppProperties props) {
        this.http = http;
        this.mapper = mapper;
        this.patcher = patcher;
        this.zones = zones;
        this.cache = cache;
        this.props = props.getMap().getBasemap();
    }

    public static String normalizeTheme(String theme) {
        if (theme == null || theme.isBlank() || LIGHT.equalsIgnoreCase(theme)) {
            return LIGHT;
        }
        if (DARK.equalsIgnoreCase(theme)) {
            return DARK;
        }
        throw AppException.badRequest("theme chỉ nhận light hoặc dark");
    }

    /** JSON style đã vá cho theme (light|dark). */
    public String style(String theme) {
        String t = normalizeTheme(theme);
        long now = System.currentTimeMillis();
        long ttl = props.getStyleCacheTtl().toMillis();

        CachedStyle shared = cache.getJson(GeoCache.MAP_BOUNDARIES, key(t), CachedStyle.class).orElse(null);
        if (shared != null && now - shared.fetchedAt() < ttl) {
            memory.put(t, shared);
            return shared.style();
        }
        CachedStyle mem = memory.get(t);
        if (mem != null && now - mem.fetchedAt() < ttl) {
            // Cụm Hazelcast mất bản (vd. member khởi động lại): ghi lại bản trong bộ nhớ.
            cache.putJson(GeoCache.MAP_BOUNDARIES, key(t), mem, null);
            return mem.style();
        }
        // Một luồng tải upstream cho mỗi theme; các request đồng thời chờ rồi dùng kết quả đó.
        synchronized (fetchLocks.computeIfAbsent(t, k -> new Object())) {
            CachedStyle again = memory.get(t);
            if (again != null && System.currentTimeMillis() - again.fetchedAt() < ttl) {
                return again.style();
            }
            if (System.currentTimeMillis() >= retryAt.getOrDefault(t, 0L)) {
                try {
                    CachedStyle fresh = new CachedStyle(System.currentTimeMillis(), fetchAndPatch(t));
                    memory.put(t, fresh);
                    cache.putJson(GeoCache.MAP_BOUNDARIES, key(t), fresh, null);
                    retryAt.remove(t);
                    return fresh.style();
                } catch (RuntimeException e) {
                    retryAt.put(t, System.currentTimeMillis() + RETRY_AFTER_FAILURE.toMillis());
                    log.warn("Không tải được style basemap {} ({}), dùng bản dự phòng: {}", t, url(t), e.toString());
                }
            }
        }
        CachedStyle lastGood = newest(mem, shared);
        if (lastGood != null) {
            return lastGood.style();
        }
        return fallback.computeIfAbsent(t, this::bundled);
    }

    private String fetchAndPatch(String theme) {
        String body = http.get().uri(url(theme)).accept(MediaType.APPLICATION_JSON).retrieve().body(String.class);
        try {
            JsonNode upstream = mapper.readTree(body);
            if (!upstream.path("layers").isArray() || upstream.path("layers").isEmpty()) {
                throw new IllegalStateException("style không có layers");
            }
            return mapper.writeValueAsString(patcher.patch(upstream, zones.withinGeometry(), theme));
        } catch (IOException e) {
            throw new IllegalStateException("style upstream không phải JSON hợp lệ", e);
        }
    }

    private String bundled(String theme) {
        try (InputStream in = new ClassPathResource("basemap/fallback-" + theme + ".json").getInputStream()) {
            return mapper.writeValueAsString(patcher.patch(mapper.readTree(in), zones.withinGeometry(), theme));
        } catch (IOException e) {
            throw new IllegalStateException("Thiếu style dự phòng basemap/fallback-" + theme + ".json", e);
        }
    }

    private String url(String theme) {
        return DARK.equals(theme) ? props.getDarkStyleUrl() : props.getLightStyleUrl();
    }

    private static String key(String theme) {
        return "style:" + theme;
    }

    private static CachedStyle newest(CachedStyle a, CachedStyle b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.fetchedAt() >= b.fetchedAt() ? a : b;
    }

    /** Style đã vá + thời điểm tải (epoch millis). */
    public record CachedStyle(long fetchedAt, String style) {
    }
}
