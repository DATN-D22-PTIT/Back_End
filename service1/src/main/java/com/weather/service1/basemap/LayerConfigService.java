package com.weather.service1.basemap;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Cấu hình lớp thời tiết trên bản đồ (weather_layer_configs), có bộ mặc định khi DB trống hoặc lỗi.
 * Thang màu trùng với database/mongodb/03_seed_weather_db.js.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LayerConfigService {

    public static final List<Layer> DEFAULTS = List.of(
            new Layer("temp", "Nhiệt độ", "°C", "temp",
                    stops(-10, "#3b82f6", 0, "#22d3ee", 15, "#4ade80", 25, "#facc15", 32, "#f97316", 45, "#dc2626"),
                    List.of(-10.0, 0.0, 15.0, 30.0, 45.0), 1),
            new Layer("cloud", "Mây", "%", "cloudCover",
                    stops(0, "#e0f2fe", 40, "#a5b4c8", 100, "#475569"),
                    List.of(0.0, 25.0, 50.0, 75.0, 100.0), 2),
            new Layer("wind", "Gió", "km/h", "windSpeed",
                    stops(0, "#d1fae5", 10, "#34d399", 20, "#0ea5e9", 30, "#6366f1", 50, "#a21caf"),
                    List.of(0.0, 10.0, 20.0, 30.0, 50.0), 3),
            new Layer("rain", "Mưa", "mm", "precipitation",
                    stops(0, "#eef2f7", 1, "#bae6fd", 5, "#38bdf8", 15, "#2563eb", 30, "#7c3aed", 50, "#be185d"),
                    List.of(0.0, 5.0, 15.0, 30.0, 50.0), 4));

    private static final long TTL_MILLIS = 5 * 60 * 1000L;

    private final MongoTemplate mongo;
    private volatile List<Layer> cached;
    private volatile long cachedAt;

    /** Các lớp đang bật, sắp theo sortOrder. Lớp mặc định nào không có trong DB thì bổ sung từ DEFAULTS. */
    public List<Layer> layers() {
        List<Layer> current = cached;
        if (current != null && System.currentTimeMillis() - cachedAt < TTL_MILLIS) {
            return current;
        }
        List<Layer> loaded = load();
        cached = loaded;
        cachedAt = System.currentTimeMillis();
        return loaded;
    }

    public Optional<Layer> layer(String key) {
        Optional<Layer> fromDb = layers().stream().filter(l -> l.key().equals(key)).findFirst();
        return fromDb.isPresent() ? fromDb : DEFAULTS.stream().filter(l -> l.key().equals(key)).findFirst();
    }

    private List<Layer> load() {
        try {
            List<Layer> result = new ArrayList<>();
            List<String> seen = new ArrayList<>();
            for (Document d : mongo.getCollection("weather_layer_configs").find()) {
                String key = String.valueOf(d.get("_id"));
                seen.add(key);
                if (!Boolean.TRUE.equals(d.getBoolean("active"))) {
                    continue;
                }
                List<List<Object>> stops = new ArrayList<>();
                for (Object s : d.getList("stops", Object.class, List.of())) {
                    if (s instanceof List<?> pair && pair.size() == 2) {
                        stops.add(List.of(((Number) pair.get(0)).doubleValue(), String.valueOf(pair.get(1))));
                    }
                }
                List<Double> ticks = d.getList("ticks", Number.class, List.of()).stream().map(Number::doubleValue).toList();
                Number sort = d.get("sortOrder", Number.class);
                Layer def = DEFAULTS.stream().filter(l -> l.key().equals(key)).findFirst().orElse(null);
                result.add(new Layer(key,
                        d.getString("displayName"),
                        Optional.ofNullable(d.getString("unit")).orElse(def == null ? null : def.unit()),
                        d.getString("metricField"),
                        stops.size() >= 2 ? stops : (def == null ? stops : def.stops()),
                        ticks.isEmpty() && def != null ? def.ticks() : ticks,
                        sort == null ? 99 : sort.intValue()));
            }
            DEFAULTS.stream().filter(l -> !seen.contains(l.key())).forEach(result::add);
            result.sort((a, b) -> Integer.compare(a.sortOrder(), b.sortOrder()));
            return List.copyOf(result);
        } catch (RuntimeException e) {
            log.warn("Không đọc được weather_layer_configs, dùng cấu hình mặc định: {}", e.getMessage());
            return DEFAULTS;
        }
    }

    private static List<List<Object>> stops(Object... values) {
        List<List<Object>> out = new ArrayList<>();
        for (int i = 0; i < values.length; i += 2) {
            out.add(List.of(((Number) values[i]).doubleValue(), values[i + 1]));
        }
        return List.copyOf(out);
    }

    /** Một lớp thời tiết: stops = [[giá trị, "#rrggbb"], ...]. */
    public record Layer(String key, String label, String unit, String metricField, List<List<Object>> stops,
                        List<Double> ticks, @JsonIgnore int sortOrder) {
    }
}
