package com.weather.service1.weather.service;

import com.mongodb.client.model.InsertManyOptions;
import com.mongodb.client.model.ReplaceOneModel;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.model.WriteModel;
import com.weather.service1.boundary.GeoSeeder;
import com.weather.service1.boundary.SpecialZones;
import com.weather.service1.boundary.UnitCatalog;
import com.weather.service1.weather.client.OpenMeteoClient;
import com.weather.service1.weather.client.OpenMeteoClient.CurrentWeather;
import com.weather.service1.weather.client.OpenMeteoClient.Location;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Job nạp thời tiết từ Open-Meteo:
 * <ul>
 *   <li>tỉnh: 34 tâm tỉnh + 2 điểm đảo (cell_selection=sea) -> region_weather_current (_id = mã tỉnh; đảo lưu theo mã đặc khu 20333/22736);</li>
 *   <li>lưới: các điểm của {@link GridService} -> weather_grid_data (time-series).</li>
 * </ul>
 * Mỗi lần chạy ghi 1 bản raw_weather_ingestions và cập nhật weather_data_sources.OPEN_METEO (lastSyncAt/status).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeatherIngestionService {

    public static final String SOURCE = "OPEN_METEO";

    private final OpenMeteoClient client;
    private final MongoTemplate mongo;
    private final UnitCatalog catalog;
    private final SpecialZones zones;
    private final GridService grid;
    private final WeatherSnapshots snapshots;

    private final AtomicBoolean provinceRunning = new AtomicBoolean();
    private final AtomicBoolean gridRunning = new AtomicBoolean();

    /** Thời tiết hiện tại cho 34 tỉnh + 2 đặc khu. Trả số bản ghi đã ghi (-1 nếu đang chạy). */
    public int runProvinceJob() {
        if (!provinceRunning.compareAndSet(false, true)) {
            return -1;
        }
        Instant started = Instant.now();
        try {
            List<Location> land = catalog.provinces().stream()
                    .map(p -> new Location(p.code(), p.lat(), p.lon())).toList();
            List<Location> sea = new ArrayList<>();
            for (SpecialZones.Zone z : zones.zones()) {
                catalog.commune(z.communeCode()).ifPresent(c -> sea.add(new Location(c.code(), c.lat(), c.lon())));
            }
            List<CurrentWeather> results = new ArrayList<>(client.current(land, false));
            if (!sea.isEmpty()) {
                results.addAll(client.current(sea, true));
            }
            Date now = new Date();
            List<WriteModel<Document>> ops = new ArrayList<>();
            for (CurrentWeather r : results) {
                Document doc = new Document("_id", r.location().id())
                        .append("observedAt", Date.from(r.observedAt()))
                        .append("metrics", r.metrics().toDocument())
                        .append("sourceCode", SOURCE)
                        .append("location", new Document("type", "Point")
                                .append("coordinates", List.of(r.location().lon(), r.location().lat())))
                        .append("updatedAt", now);
                ops.add(new ReplaceOneModel<>(new Document("_id", r.location().id()), doc, new ReplaceOptions().upsert(true)));
            }
            mongo.getCollection(WeatherSnapshots.REGION_CURRENT).bulkWrite(ops);
            snapshots.refreshRegions();
            Instant observedAt = results.stream().map(CurrentWeather::observedAt).max(Comparator.naturalOrder()).orElse(null);
            logIngestion("PROVINCE_CURRENT", started, "PROCESSED", null,
                    Map.of("requested", land.size() + sea.size(), "received", results.size(), "written", ops.size(),
                            "observedAt", observedAt == null ? "" : observedAt.toString()));
            markSource(true);
            log.info("Thời tiết tỉnh: ghi {} bản ghi region_weather_current (observedAt {})", ops.size(), observedAt);
            return ops.size();
        } catch (RuntimeException e) {
            log.warn("Job thời tiết tỉnh lỗi: {}", e.toString());
            logIngestion("PROVINCE_CURRENT", started, "FAILED", e.getMessage(), Map.of());
            markSource(false);
            return 0;
        } finally {
            provinceRunning.set(false);
        }
    }

    /** Thời tiết hiện tại cho lưới điểm -> weather_grid_data. Bỏ qua điểm đã có bản ghi cùng observedAt. */
    public int runGridJob() {
        if (!gridRunning.compareAndSet(false, true)) {
            return -1;
        }
        Instant started = Instant.now();
        try {
            List<GridService.GridPoint> points = grid.points();
            List<Location> land = points.stream().filter(p -> !p.sea()).map(p -> new Location(p.id(), p.lat(), p.lon())).toList();
            List<Location> sea = points.stream().filter(GridService.GridPoint::sea).map(p -> new Location(p.id(), p.lat(), p.lon())).toList();
            List<CurrentWeather> results = new ArrayList<>(client.current(land, false));
            if (!sea.isEmpty()) {
                results.addAll(client.current(sea, true));
            }
            Map<String, WeatherSnapshots.Entry> latest = snapshots.loadGrid().values();
            List<Document> docs = new ArrayList<>();
            for (CurrentWeather r : results) {
                WeatherSnapshots.Entry prev = latest.get(r.location().id());
                if (prev != null && Objects.equals(prev.observedAt(), r.observedAt())) {
                    continue;
                }
                docs.add(new Document("observedAt", Date.from(r.observedAt()))
                        .append("meta", new Document("gridId", r.location().id()).append("sourceCode", SOURCE))
                        .append("metrics", r.metrics().toDocument()));
            }
            if (!docs.isEmpty()) {
                mongo.getCollection(GeoSeeder.GRID_DATA).insertMany(docs, new InsertManyOptions().ordered(false));
            }
            snapshots.refreshGrid();
            logIngestion("GRID_CURRENT", started, "PROCESSED", null,
                    Map.of("requested", land.size() + sea.size(), "received", results.size(), "written", docs.size()));
            markSource(true);
            log.info("Thời tiết lưới: {} điểm, ghi {} bản ghi weather_grid_data", results.size(), docs.size());
            return docs.size();
        } catch (RuntimeException e) {
            log.warn("Job thời tiết lưới lỗi: {}", e.toString());
            logIngestion("GRID_CURRENT", started, "FAILED", e.getMessage(), Map.of());
            markSource(false);
            return 0;
        } finally {
            gridRunning.set(false);
        }
    }

    private void logIngestion(String job, Instant started, String status, String error, Map<String, Object> summary) {
        try {
            Date now = new Date();
            Document doc = new Document("sourceCode", SOURCE)
                    .append("dataType", "JSON")
                    .append("collectedAt", Date.from(started))
                    .append("regionCode", null)
                    .append("status", status)
                    .append("dataPath", null)
                    .append("errorMessage", error == null ? null : truncate(error, 500))
                    .append("processedAt", now)
                    .append("createdAt", now)
                    .append("content", new Document("job", job).append("service", "service1")
                            .append("durationMs", now.getTime() - started.toEpochMilli())
                            .append("summary", new Document(summary)));
            mongo.getCollection("raw_weather_ingestions").insertOne(doc);
        } catch (RuntimeException e) {
            log.warn("Không ghi được raw_weather_ingestions: {}", e.getMessage());
        }
    }

    private void markSource(boolean ok) {
        try {
            Date now = new Date();
            Document set = new Document("status", ok ? "ACTIVE" : "ERROR").append("updatedAt", now);
            if (ok) {
                set.append("lastSyncAt", now);
            }
            mongo.getCollection(GeoSeeder.DATA_SOURCES).updateOne(new Document("_id", SOURCE),
                    new Document("$set", set).append("$setOnInsert", new Document("name", "Open-Meteo Forecast API")
                            .append("type", "EXTERNAL_API").append("connectionMethod", "REST")
                            .append("endpointUrl", "https://api.open-meteo.com/v1/forecast").append("createdAt", now)),
                    new UpdateOptions().upsert(true));
        } catch (RuntimeException e) {
            log.warn("Không cập nhật được weather_data_sources: {}", e.getMessage());
        }
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
