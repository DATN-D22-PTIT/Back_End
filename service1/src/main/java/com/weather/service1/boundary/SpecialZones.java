package com.weather.service1.boundary;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weather.service1.common.GeoJsonGeometries;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.prep.PreparedGeometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Vùng phủ Hoàng Sa (Đặc khu Hoàng Sa, TP. Đà Nẵng) và Trường Sa (Đặc khu Trường Sa, tỉnh Khánh Hòa)
 * từ classpath:geo/special-zones.geojson. Điểm nằm trong vùng phủ (kể cả trên biển) luôn thuộc đặc khu tương ứng.
 */
@Component
public class SpecialZones {

    public static final String HOANG_SA = "HOANG_SA";
    public static final String TRUONG_SA = "TRUONG_SA";

    private final List<Zone> zones;
    private final List<PreparedGeometry> prepared;
    private final ObjectNode withinGeometry;

    public SpecialZones(ObjectMapper mapper) {
        List<Zone> list = new ArrayList<>();
        List<PreparedGeometry> preparedList = new ArrayList<>();
        ObjectNode multi = mapper.createObjectNode();
        multi.put("type", "MultiPolygon");
        ArrayNode polygons = multi.putArray("coordinates");
        try (InputStream in = new ClassPathResource("geo/special-zones.geojson").getInputStream()) {
            for (JsonNode f : mapper.readTree(in).path("features")) {
                JsonNode p = f.path("properties");
                JsonNode g = f.path("geometry");
                Geometry geometry = GeoJsonGeometries.toJts(g);
                list.add(new Zone(p.path("zone").asText(), p.path("communeCode").asText(), p.path("provinceCode").asText(),
                        p.path("communeLabel").asText(), p.path("mapLabel").asText(),
                        p.path("labelPoint").get(0).asDouble(), p.path("labelPoint").get(1).asDouble(), geometry));
                preparedList.add(PreparedGeometryFactory.prepare(geometry));
                if ("Polygon".equals(g.path("type").asText())) {
                    polygons.add(g.path("coordinates").deepCopy());
                } else {
                    g.path("coordinates").forEach(c -> polygons.add(c.deepCopy()));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Không đọc được geo/special-zones.geojson", e);
        }
        if (list.size() != 2) {
            throw new IllegalStateException("special-zones.geojson phải có đúng 2 vùng (HOANG_SA, TRUONG_SA)");
        }
        this.zones = List.copyOf(list);
        this.prepared = List.copyOf(preparedList);
        this.withinGeometry = multi;
    }

    /** Vùng đặc khu chứa điểm (lon, lat), nếu có. */
    public Optional<Zone> find(double lon, double lat) {
        var point = GeoJsonGeometries.point(lon, lat);
        for (int i = 0; i < zones.size(); i++) {
            if (prepared.get(i).covers(point)) {
                return Optional.of(zones.get(i));
            }
        }
        return Optional.empty();
    }

    public Optional<Zone> byCommune(String communeCode) {
        return zones.stream().filter(z -> z.communeCode().equals(communeCode)).findFirst();
    }

    public List<Zone> zones() {
        return zones;
    }

    /** MultiPolygon GeoJSON của cả 2 vùng (dùng cho biểu thức "within" trong style basemap). Trả bản sao. */
    public ObjectNode withinGeometry() {
        return withinGeometry.deepCopy();
    }

    /** Thông tin một vùng đặc khu. */
    public record Zone(String zone, String communeCode, String provinceCode, String communeLabel, String mapLabel,
                       double labelLon, double labelLat, Geometry geometry) {
    }
}
