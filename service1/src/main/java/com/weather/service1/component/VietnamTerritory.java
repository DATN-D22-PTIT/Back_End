package com.weather.service1.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.GeoResources;
import com.weather.service1.model.MarineForecast;
import com.weather.service1.util.GeoJsonUtils;
import com.weather.service1.util.GeoMathUtils;
import lombok.extern.slf4j.Slf4j;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.prep.PreparedGeometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;
import org.locationtech.jts.simplify.DouglasPeuckerSimplifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Lãnh thổ Việt Nam cho tính toán bão (thuần, không I/O sau khi khởi tạo): ranh giới 34 tỉnh (PIP, làm đơn giản ~1 km để
 * tính khoảng cách nhanh) + vùng phủ Hoàng Sa / Trường Sa ({@link SpecialZones}) và vùng Biển Đông gần đúng
 * (app.storm.east-sea). Tỉnh ven biển = tỉnh có điểm ngoài khơi (COAST) trong app.marine.points.
 */
@Slf4j
@Component
public class VietnamTerritory {

    /** Sai số làm đơn giản ranh giới (độ, ~1 km): đủ cho ngưỡng hàng trăm km của bão. */
    private static final double SIMPLIFY_TOLERANCE = 0.01;

    private final List<Area> provinces = new ArrayList<>();
    private final List<Area> zones = new ArrayList<>();
    private final Set<String> coastal;
    private final PreparedGeometry eastSea;

    public VietnamTerritory(ObjectMapper mapper, SpecialZones specialZones, AppProperties props) {
        try (InputStream in = GeoJsonUtils.open(new ClassPathResource(GeoResources.PROVINCES_PIP))) {
            GeoJsonUtils.forEachFeature(mapper, in, f -> provinces.add(area(f.path("properties").path("code").asText(),
                    DouglasPeuckerSimplifier.simplify(GeoJsonUtils.toJts(f.path("geometry")), SIMPLIFY_TOLERANCE))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        specialZones.zones().forEach(z -> zones.add(area(z.provinceCode(), z.geometry())));
        this.coastal = props.getMarine().getPoints().stream()
                .filter(p -> MarineForecast.KIND_COAST.equals(p.getKind()) && p.getProvinceCode() != null
                        && !p.getProvinceCode().isBlank())
                .map(AppProperties.MarinePoint::getProvinceCode)
                .collect(Collectors.toUnmodifiableSet());
        List<List<Double>> ring = props.getStorm().getEastSea();
        Coordinate[] cs = ring.stream().map(p -> new Coordinate(p.get(0), p.get(1))).toArray(Coordinate[]::new);
        if (cs.length > 0 && !cs[0].equals2D(cs[cs.length - 1])) {
            Coordinate[] closed = new Coordinate[cs.length + 1];
            System.arraycopy(cs, 0, closed, 0, cs.length);
            closed[cs.length] = cs[0];
            cs = closed;
        }
        this.eastSea = PreparedGeometryFactory.prepare(GeoJsonUtils.FACTORY.createPolygon(cs));
        log.info("Lãnh thổ cho tính toán bão: {} tỉnh ({} ven biển), {} vùng đặc khu", provinces.size(), coastal.size(), zones.size());
    }

    /** Khoảng cách nhỏ nhất (km) tới đất liền 34 tỉnh hoặc vùng Hoàng Sa / Trường Sa; 0 nếu nằm trong. */
    public double distanceKm(double lat, double lon) {
        double best = Double.MAX_VALUE;
        for (Area a : provinces) {
            best = Math.min(best, distance(a, lat, lon, best));
        }
        for (Area a : zones) {
            best = Math.min(best, distance(a, lat, lon, best));
        }
        return best / 1000.0;
    }

    /** Điểm nằm trong vùng Biển Đông (đa giác gần đúng app.storm.east-sea). */
    public boolean inEastSea(double lat, double lon) {
        return eastSea.covers(GeoJsonUtils.point(lon, lat));
    }

    /**
     * Tỉnh ven biển có ranh giới cách điểm không quá {@code km}, kèm tỉnh quản lý Hoàng Sa (48) / Trường Sa (56) khi điểm cách
     * vùng đặc khu không quá {@code km}; sắp theo mã.
     */
    public List<String> nearRegions(double lat, double lon, double km) {
        double limit = km * 1000.0;
        Set<String> out = new TreeSet<>();
        for (Area a : provinces) {
            if (coastal.contains(a.code()) && distance(a, lat, lon, limit) <= limit) {
                out.add(a.code());
            }
        }
        for (Area a : zones) {
            if (distance(a, lat, lon, limit) <= limit) {
                out.add(a.code());
            }
        }
        return List.copyOf(out);
    }

    /** Tỉnh ven biển (có điểm COAST). */
    public Set<String> coastalProvinces() {
        return coastal;
    }

    /** Khoảng cách (m) tới vùng; cận dưới theo hộp bao đã lớn hơn {@code upTo} thì trả cận dưới đó (bỏ qua tính chính xác). */
    private static double distance(Area a, double lat, double lon, double upTo) {
        Envelope e = a.envelope();
        double lower = GeoMathUtils.envelopeDistanceMeters(e.getMinX(), e.getMinY(), e.getMaxX(), e.getMaxY(), lon, lat);
        if (lower > upTo) {
            return lower;
        }
        if (a.prepared().covers(GeoJsonUtils.point(lon, lat))) {
            return 0;
        }
        return GeoMathUtils.distanceMeters(a.geometry(), lon, lat);
    }

    private static Area area(String code, Geometry geometry) {
        return new Area(code, geometry, PreparedGeometryFactory.prepare(geometry), geometry.getEnvelopeInternal());
    }

    private record Area(String code, Geometry geometry, PreparedGeometry prepared, Envelope envelope) {
    }
}
