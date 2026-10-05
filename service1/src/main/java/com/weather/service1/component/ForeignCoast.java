package com.weather.service1.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.constant.GeoResources;
import com.weather.service1.util.GeoJsonUtils;
import com.weather.service1.util.GeoMathUtils;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Dải đất liền ven biển của nước láng giềng quanh vùng biển Việt Nam (classpath:geo/foreign-coast.geojson): Campuchia,
 * Thái Lan (đất liền) và Trung Quốc (đất liền + đảo Hải Nam). Nguồn Natural Earth 1:10m Admin 0 Countries (public domain),
 * chỉ giữ phần đất cách biển dưới ~44 km, trừ hành lang ~2 km quanh lãnh thổ Việt Nam, đã đơn giản hóa (chi tiết ở
 * "metadata" của file).
 * <p>
 * Dữ liệu KHÔNG chứa đảo nào khác ngoài Hải Nam: không có yêu sách nước ngoài với Hoàng Sa / Trường Sa hay bất kỳ đảo nào
 * của Việt Nam; khởi động lỗi nếu một vùng giao với vùng đặc khu ({@link SpecialZones}). Chỉ dùng để so khoảng cách khi
 * reverse geocode điểm trên biển, không vẽ lên bản đồ.
 */
@Component
public class ForeignCoast {

    private final List<Land> lands;

    public ForeignCoast(ObjectMapper mapper, SpecialZones zones) {
        List<Land> list = new ArrayList<>();
        try (InputStream in = new ClassPathResource(GeoResources.FOREIGN_COAST).getInputStream()) {
            for (JsonNode f : mapper.readTree(in).path("features")) {
                Geometry geometry = GeoJsonUtils.toJts(f.path("geometry"));
                String country = f.path("properties").path("countryCode").asText();
                for (SpecialZones.Zone z : zones.zones()) {
                    if (geometry.intersects(z.geometry())) {
                        throw new IllegalStateException(GeoResources.FOREIGN_COAST + ": vùng " + country + " giao với " + z.zone());
                    }
                }
                list.add(new Land(country, geometry, geometry.getEnvelopeInternal()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Không đọc được " + GeoResources.FOREIGN_COAST, e);
        }
        if (list.isEmpty()) {
            throw new IllegalStateException(GeoResources.FOREIGN_COAST + " không có vùng nào");
        }
        this.lands = List.copyOf(list);
    }

    /**
     * Đất nước ngoài gần điểm (lon, lat) nhất có khoảng cách NHỎ HƠN maxMeters (0 nếu điểm nằm trên đất đó);
     * không có trong bán kính -> empty.
     */
    public Optional<Nearest> nearestWithin(double lon, double lat, double maxMeters) {
        Nearest best = null;
        for (Land land : lands) {
            Envelope e = land.envelope();
            double bound = best == null ? maxMeters : best.distanceMeters();
            if (GeoMathUtils.envelopeDistanceMeters(e.getMinX(), e.getMinY(), e.getMaxX(), e.getMaxY(), lon, lat) >= bound) {
                continue;
            }
            double d = GeoMathUtils.distanceMeters(land.geometry(), lon, lat);
            if (d < bound) {
                best = new Nearest(land.countryCode(), d);
            }
        }
        return Optional.ofNullable(best);
    }

    /** countryCode viết thường (cn, kh, th). */
    public record Nearest(String countryCode, double distanceMeters) {
    }

    private record Land(String countryCode, Geometry geometry, Envelope envelope) {
    }
}
