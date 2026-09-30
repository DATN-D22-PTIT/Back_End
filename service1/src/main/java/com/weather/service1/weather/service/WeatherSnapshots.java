package com.weather.service1.weather.service;

import com.weather.service1.boundary.GeoSeeder;
import com.weather.service1.common.GeoCache;
import com.weather.service1.weather.client.WeatherMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ảnh chụp thời tiết mới nhất: theo vùng (region_weather_current) và theo điểm lưới (weather_grid_data).
 * Đọc qua Hazelcast "weather-current" (TTL 900s) -> MongoDB. Job ghi xong sẽ cập nhật lại cache.
 * Ngoài ảnh chụp chung "snapshot:regions", mỗi vùng còn được ghi theo khóa mã vùng ("01", "20333"...) như quy ước
 * của hazelcast-service để service khác đọc được.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeatherSnapshots {

    public static final String REGION_CURRENT = "region_weather_current";
    static final String KEY_REGIONS = "snapshot:regions";
    static final String KEY_GRID = "snapshot:grid";
    private static final Duration GRID_CACHE_TTL = Duration.ofMinutes(10);
    private static final Duration GRID_LOOKBACK = Duration.ofHours(6);

    private final MongoTemplate mongo;
    private final GeoCache cache;

    /** Thời tiết hiện tại theo mã vùng (34 tỉnh + 2 đặc khu). */
    public Snapshot regions() {
        return cache.getJson(GeoCache.MAP_WEATHER_CURRENT, KEY_REGIONS, Snapshot.class).orElseGet(() -> {
            Snapshot s = loadRegions();
            if (!s.values().isEmpty()) {
                publishRegions(s);
            }
            return s;
        });
    }

    /** Giá trị mới nhất của mỗi điểm lưới (gridId -> thời tiết). */
    public Snapshot grid() {
        return cache.getJson(GeoCache.MAP_WEATHER_CURRENT, KEY_GRID, Snapshot.class).orElseGet(() -> {
            Snapshot s = loadGrid();
            if (!s.values().isEmpty()) {
                cache.putJson(GeoCache.MAP_WEATHER_CURRENT, KEY_GRID, s, GRID_CACHE_TTL);
            }
            return s;
        });
    }

    /** Gọi sau khi job ghi dữ liệu mới. */
    public void refreshRegions() {
        publishRegions(loadRegions());
    }

    private void publishRegions(Snapshot s) {
        cache.putJson(GeoCache.MAP_WEATHER_CURRENT, KEY_REGIONS, s, null);
        s.values().forEach((code, entry) -> cache.putJson(GeoCache.MAP_WEATHER_CURRENT, code, entry, null));
    }

    public void refreshGrid() {
        cache.putJson(GeoCache.MAP_WEATHER_CURRENT, KEY_GRID, loadGrid(), GRID_CACHE_TTL);
    }

    Snapshot loadRegions() {
        Map<String, Entry> values = new LinkedHashMap<>();
        try {
            for (Document d : mongo.getCollection(REGION_CURRENT).find()) {
                Date observedAt = d.getDate("observedAt");
                if (observedAt != null) {
                    values.put(String.valueOf(d.get("_id")),
                            new Entry(observedAt.toInstant(), WeatherMetrics.fromDocument(d.get("metrics", Document.class))));
                }
            }
        } catch (RuntimeException e) {
            log.warn("Không đọc được {}: {}", REGION_CURRENT, e.getMessage());
        }
        return new Snapshot(values);
    }

    Snapshot loadGrid() {
        Map<String, Entry> values = new LinkedHashMap<>();
        try {
            List<Document> pipeline = List.of(
                    new Document("$match", new Document("observedAt", new Document("$gte", Date.from(Instant.now().minus(GRID_LOOKBACK))))),
                    new Document("$sort", new Document("observedAt", -1)),
                    new Document("$group", new Document("_id", "$meta.gridId")
                            .append("observedAt", new Document("$first", "$observedAt"))
                            .append("metrics", new Document("$first", "$metrics"))));
            for (Document d : mongo.getCollection(GeoSeeder.GRID_DATA).aggregate(pipeline)) {
                values.put(String.valueOf(d.get("_id")),
                        new Entry(d.getDate("observedAt").toInstant(), WeatherMetrics.fromDocument(d.get("metrics", Document.class))));
            }
        } catch (RuntimeException e) {
            log.warn("Không đọc được {}: {}", GeoSeeder.GRID_DATA, e.getMessage());
        }
        return new Snapshot(values);
    }

    public record Snapshot(Map<String, Entry> values) {
        public Snapshot {
            values = values == null ? Map.of() : values;
        }
    }

    public record Entry(Instant observedAt, WeatherMetrics metrics) {
    }
}
