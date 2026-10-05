package com.weather.service1.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.commons.exception.AppException;
import com.weather.service1.cache.GeoCache;
import com.weather.service1.client.BasemapStyleClient;
import com.weather.service1.component.SpecialZones;
import com.weather.service1.component.StylePatcher;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.CacheNames;
import com.weather.service1.constant.MapThemes;
import com.weather.service1.service.StyleService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tải style OpenFreeMap qua {@link BasemapStyleClient}, vá bằng {@link StylePatcher}, cache app.map.basemap.style-cache-ttl
 * (mặc định 24h) qua {@link GeoCache} (khóa "style:v&lt;StylePatcher.VERSION&gt;:&lt;theme&gt;") kèm bản trong bộ nhớ; upstream lỗi thì trả bản tốt gần nhất
 * hoặc style dự phòng classpath:basemap/fallback-&lt;theme&gt;.json, và chỉ thử tải lại sau app.map.basemap.retry-after-failure.
 */
@Slf4j
@Service
public class StyleServiceImpl implements StyleService {

    private final BasemapStyleClient styleClient;
    private final ObjectMapper mapper;
    private final StylePatcher patcher;
    private final SpecialZones zones;
    private final GeoCache cache;
    private final AppProperties.Basemap props;
    private final Map<String, CachedStyle> memory = new ConcurrentHashMap<>();
    private final Map<String, Long> retryAt = new ConcurrentHashMap<>();
    private final Map<String, String> fallback = new ConcurrentHashMap<>();
    private final Map<String, Object> fetchLocks = new ConcurrentHashMap<>();

    public StyleServiceImpl(BasemapStyleClient styleClient, ObjectMapper mapper, StylePatcher patcher,
                            SpecialZones zones, GeoCache cache, AppProperties props) {
        this.styleClient = styleClient;
        this.mapper = mapper;
        this.patcher = patcher;
        this.zones = zones;
        this.cache = cache;
        this.props = props.getMap().getBasemap();
    }

    @Override
    public String style(String theme) {
        String t = normalizeTheme(theme);
        long now = System.currentTimeMillis();
        long ttl = props.getStyleCacheTtl().toMillis();

        CachedStyle shared = cache.getJson(CacheNames.BOUNDARIES, key(t), CachedStyle.class).orElse(null);
        if (shared != null && now - shared.fetchedAt() < ttl) {
            memory.put(t, shared);
            return shared.style();
        }
        CachedStyle mem = memory.get(t);
        if (mem != null && now - mem.fetchedAt() < ttl) {
            // Cụm Hazelcast mất bản (vd. member khởi động lại): ghi lại bản trong bộ nhớ.
            cache.putJson(CacheNames.BOUNDARIES, key(t), mem, null);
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
                    cache.putJson(CacheNames.BOUNDARIES, key(t), fresh, null);
                    retryAt.remove(t);
                    return fresh.style();
                } catch (RuntimeException e) {
                    retryAt.put(t, System.currentTimeMillis() + props.getRetryAfterFailure().toMillis());
                    log.warn("Không tải được style basemap {} ({}), dùng bản dự phòng: {}", t, styleClient.styleUrl(t), e.toString());
                }
            }
        }
        CachedStyle lastGood = newest(mem, shared);
        if (lastGood != null) {
            return lastGood.style();
        }
        return fallback.computeIfAbsent(t, this::bundled);
    }

    /** Chuẩn hóa theme: rỗng / "light" -> light, "dark" -> dark, giá trị khác -> 400 map.theme.invalid. */
    private static String normalizeTheme(String theme) {
        if (theme == null || theme.isBlank() || MapThemes.LIGHT.equalsIgnoreCase(theme)) {
            return MapThemes.LIGHT;
        }
        if (MapThemes.DARK.equalsIgnoreCase(theme)) {
            return MapThemes.DARK;
        }
        throw AppException.badRequest("map.theme.invalid");
    }

    private String fetchAndPatch(String theme) {
        String body = styleClient.fetchStyle(theme);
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

    /** Khóa kèm phiên bản cách vá: đổi logic vá thì không dùng lại style đã vá theo cách cũ còn trong cache. */
    private static String key(String theme) {
        return "style:v" + StylePatcher.VERSION + ":" + theme;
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
