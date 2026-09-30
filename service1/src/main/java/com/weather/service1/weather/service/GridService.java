package com.weather.service1.weather.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.model.ReplaceOneModel;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.WriteModel;
import com.weather.service1.boundary.GeoSeeder;
import com.weather.service1.boundary.SpecialZones;
import com.weather.service1.boundary.UnitCatalog;
import com.weather.service1.common.GeoJsonGeometries;
import com.weather.service1.common.GeoMath;
import com.weather.service1.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.locationtech.jts.geom.prep.PreparedGeometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Lưới điểm thời tiết: điểm cách đều {@code app.weather.grid-spacing} độ nằm trên đất liền Việt Nam
 * (theo ranh giới tỉnh PIP) + 2 điểm biển cho Hoàng Sa / Trường Sa. Mỗi xã được gán sẵn điểm lưới gần tâm xã nhất
 * (đặc khu Hoàng Sa / Trường Sa dùng điểm biển của mình).
 */
@Slf4j
@Service
public class GridService {

    private final MongoTemplate mongo;
    private final List<GridPoint> points;
    private final Map<String, GridPoint> byId;
    private final Map<String, String> communeToGrid;

    public GridService(MongoTemplate mongo, ObjectMapper mapper, UnitCatalog catalog, SpecialZones zones, AppProperties props) {
        this.mongo = mongo;
        AppProperties.Weather w = props.getWeather();

        Map<String, PreparedGeometry> provinces = new LinkedHashMap<>();
        try (InputStream in = GeoJsonGeometries.open(new ClassPathResource("geo/pip/provinces-pip.geojson.gz"))) {
            UnitCatalog.forEachFeature(mapper, in, f -> provinces.put(f.path("properties").path("code").asText(),
                    PreparedGeometryFactory.prepare(GeoJsonGeometries.toJts(f.path("geometry")))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        List<GridPoint> list = new ArrayList<>();
        double step = w.getGridSpacing();
        int rows = (int) Math.floor((w.getGridMaxLat() - w.getGridMinLat()) / step + 1e-9);
        int cols = (int) Math.floor((w.getGridMaxLon() - w.getGridMinLon()) / step + 1e-9);
        for (int i = 0; i <= rows; i++) {
            double lat = GeoMath.round(w.getGridMinLat() + i * step, 4);
            for (int j = 0; j <= cols; j++) {
                double lon = GeoMath.round(w.getGridMinLon() + j * step, 4);
                var point = GeoJsonGeometries.point(lon, lat);
                for (Map.Entry<String, PreparedGeometry> p : provinces.entrySet()) {
                    if (p.getValue().covers(point)) {
                        list.add(new GridPoint(id(lat, lon), lat, lon, p.getKey(), false, null));
                        break;
                    }
                }
            }
        }
        // Điểm biển: đảo chính của 2 đặc khu (tâm xã trong danh mục).
        for (SpecialZones.Zone z : zones.zones()) {
            catalog.commune(z.communeCode()).ifPresent(c -> {
                double lat = GeoMath.round(c.lat(), 4);
                double lon = GeoMath.round(c.lon(), 4);
                list.add(new GridPoint(id(lat, lon), lat, lon, z.provinceCode(), true, z.communeCode()));
            });
        }
        this.points = Collections.unmodifiableList(list);
        Map<String, GridPoint> ids = new LinkedHashMap<>();
        list.forEach(p -> ids.put(p.id(), p));
        this.byId = Collections.unmodifiableMap(ids);

        Map<String, String> mapping = new HashMap<>();
        List<GridPoint> land = list.stream().filter(p -> !p.sea()).toList();
        for (UnitCatalog.CommuneInfo c : catalog.communes()) {
            Optional<GridPoint> own = list.stream().filter(p -> c.code().equals(p.communeCode())).findFirst();
            if (own.isPresent()) {
                mapping.put(c.code(), own.get().id());
                continue;
            }
            GridPoint best = null;
            double bestKm = Double.MAX_VALUE;
            for (GridPoint p : land) {
                double km = GeoMath.distanceKm(c.lat(), c.lon(), p.lat(), p.lon());
                if (km < bestKm) {
                    bestKm = km;
                    best = p;
                }
            }
            if (best != null) {
                mapping.put(c.code(), best.id());
            }
        }
        this.communeToGrid = Collections.unmodifiableMap(mapping);
        log.info("Lưới thời tiết: {} điểm đất liền + {} điểm biển (bước {}°), gán {} xã",
                land.size(), list.size() - land.size(), step, mapping.size());
    }

    public List<GridPoint> points() {
        return points;
    }

    public Optional<GridPoint> point(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    /** Điểm lưới đã gán cho xã. */
    public Optional<String> gridOf(String communeCode) {
        return Optional.ofNullable(communeToGrid.get(communeCode));
    }

    /** Ghi grid_points (_id = "lat,lon"), idempotent. */
    public void persist() {
        List<WriteModel<Document>> ops = new ArrayList<>();
        for (GridPoint p : points) {
            Document doc = new Document("_id", p.id())
                    .append("location", new Document("type", "Point").append("coordinates", List.of(p.lon(), p.lat())))
                    .append("regionCode", p.regionCode())
                    .append("cellSelection", p.sea() ? "sea" : "land");
            if (p.communeCode() != null) {
                doc.append("communeCode", p.communeCode());
            }
            ops.add(new ReplaceOneModel<>(new Document("_id", p.id()), doc, new ReplaceOptions().upsert(true)));
        }
        if (!ops.isEmpty()) {
            mongo.getCollection(GeoSeeder.GRID_POINTS).bulkWrite(ops);
        }
        log.info("grid_points: {} điểm", points.size());
    }

    static String id(double lat, double lon) {
        return BigDecimal.valueOf(lat).stripTrailingZeros().toPlainString() + ","
                + BigDecimal.valueOf(lon).stripTrailingZeros().toPlainString();
    }

    /** Một điểm lưới. sea = dùng cell_selection=sea; communeCode chỉ có với điểm đặc khu. */
    public record GridPoint(String id, double lat, double lon, String regionCode, boolean sea, String communeCode) {
    }
}
