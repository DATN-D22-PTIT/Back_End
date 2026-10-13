package com.weather.service1.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.constant.GeoResources;
import com.weather.service1.util.GeoJsonUtils;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Geometry;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

class ForeignCoastTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final SpecialZones zones = new SpecialZones(mapper);
    private final ForeignCoast coast = new ForeignCoast(mapper, zones);

    @Test
    void datasetIsPublicDomainNeighbouringMainlandAndHainanOnly() throws Exception {
        JsonNode fc;
        try (InputStream in = new ClassPathResource(GeoResources.FOREIGN_COAST).getInputStream()) {
            fc = mapper.readTree(in);
        }
        assertThat(fc.path("metadata").path("source").asText()).contains("Natural Earth");
        assertThat(fc.path("metadata").path("license").asText()).containsIgnoringCase("public domain");
        assertThat(fc.path("features").findValuesAsText("countryCode")).containsExactlyInAnyOrder("cn", "cn", "kh", "th");
        assertThat(fc.path("features").findValuesAsText("part")).containsOnly("mainland", "hainan");
        for (JsonNode f : fc.path("features")) {
            Geometry g = GeoJsonUtils.toJts(f.path("geometry"));
            // Không có yêu sách nước ngoài nào với Hoàng Sa / Trường Sa; phần Trung Quốc chỉ có đại lục và Hải Nam (>= 18°N).
            zones.zones().forEach(z -> assertThat(g.intersects(z.geometry())).as("%s giao %s", f.path("properties"), z.zone()).isFalse());
            if ("cn".equals(f.path("properties").path("countryCode").asText())) {
                assertThat(g.getEnvelopeInternal().getMinY()).isGreaterThanOrEqualTo(18.0);
            }
        }
    }

    @Test
    void noForeignLandAroundHoangSaTruongSaOrVietnameseIslands() {
        // Đảo Phú Lâm (Hoàng Sa), đảo Trường Sa Lớn (Trường Sa): không có đất nước ngoài trong 100 km.
        assertThat(coast.nearestWithin(112.34, 16.83, 100_000)).isEmpty();
        assertThat(coast.nearestWithin(111.92, 8.64, 100_000)).isEmpty();
        // Ngoài khơi Côn Đảo, Bạch Long Vĩ, Cô Tô: không có đất nước ngoài trong bán kính ven bờ 22 km.
        assertThat(coast.nearestWithin(106.70, 8.60, 22_000)).isEmpty();
        assertThat(coast.nearestWithin(107.75, 20.10, 22_000)).isEmpty();
        assertThat(coast.nearestWithin(107.80, 20.95, 22_000)).isEmpty();
    }

    @Test
    void distanceToNeighbouringCoast() {
        // Biển sát Kep (Campuchia) ngoài khơi Hà Tiên: bờ Campuchia cách ~3,3 km.
        ForeignCoast.Nearest kep = coast.nearestWithin(104.30, 10.45, 22_000).orElseThrow();
        assertThat(kep.countryCode()).isEqualTo("kh");
        assertThat(kep.distanceMeters()).isBetween(2_500.0, 4_500.0);
        // Vịnh Bắc Bộ phía đông Móng Cái: bờ Trung Quốc (Phòng Thành Cảng) cách ~5,7 km.
        ForeignCoast.Nearest east = coast.nearestWithin(108.20, 21.45, 22_000).orElseThrow();
        assertThat(east.countryCode()).isEqualTo("cn");
        assertThat(east.distanceMeters()).isBetween(4_500.0, 7_000.0);
        // Chỉ nhận đất gần hơn maxMeters.
        assertThat(coast.nearestWithin(108.20, 21.45, 4_000)).isEmpty();
        // Điểm trên đất liền nước ngoài: khoảng cách 0 (Khâm Châu, Hải Khẩu, Kampot).
        assertThat(coast.nearestWithin(108.62, 21.95, 1_000).orElseThrow().distanceMeters()).isZero();
        assertThat(coast.nearestWithin(110.33, 20.03, 1_000).orElseThrow().distanceMeters()).isZero();
        assertThat(coast.nearestWithin(104.18, 10.61, 1_000).orElseThrow().countryCode()).isEqualTo("kh");
        assertThat(coast.nearestWithin(101.5, 6.9, 22_000).orElseThrow().countryCode()).isEqualTo("th");
    }
}
