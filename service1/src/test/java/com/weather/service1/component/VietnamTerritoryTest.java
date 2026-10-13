package com.weather.service1.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Khoảng cách tới đất liền / Hoàng Sa / Trường Sa, vùng Biển Đông, tỉnh ven biển gần một điểm (dữ liệu classpath:geo). */
class VietnamTerritoryTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final VietnamTerritory territory = new VietnamTerritory(MAPPER, new SpecialZones(MAPPER), new AppProperties());

    @Test
    void distanceToMainlandAndArchipelagos() {
        // Hồ Gươm (trong đất liền), đảo Phú Lâm (trong vùng Hoàng Sa), Trường Sa Lớn (trong vùng Trường Sa).
        assertThat(territory.distanceKm(21.0287, 105.8522)).isZero();
        assertThat(territory.distanceKm(16.834, 112.339)).isZero();
        assertThat(territory.distanceKm(8.645, 111.92)).isZero();
        // Ngoài khơi Đà Nẵng ~0,9° kinh độ (Cù Lao Chàm gần hơn đất liền): 50-120 km.
        assertThat(territory.distanceKm(16.06, 109.2)).isBetween(50.0, 120.0);
        // Manila: gần nhất là rìa đông vùng Trường Sa (~117,4°E), ~400-700 km; Okinawa: xa hơn 1.500 km.
        assertThat(territory.distanceKm(14.6, 121.0)).isBetween(400.0, 700.0);
        assertThat(territory.distanceKm(26.2, 127.7)).isGreaterThan(1500.0);
    }

    @Test
    void eastSeaAndNearbyCoastalProvinces() {
        assertThat(territory.inEastSea(14.0, 114.0)).isTrue();
        assertThat(territory.inEastSea(20.0, 107.5)).isTrue();
        assertThat(territory.inEastSea(15.0, 125.0)).isFalse();
        assertThat(territory.coastalProvinces()).hasSize(21).contains("22", "46", "91").doesNotContain("01", "75", "80");
        // Ngoài khơi Huế ~100 km: Huế, Quảng Trị, Đà Nẵng trong 200 km; Hà Nội không ven biển, Khánh Hòa ở xa.
        assertThat(territory.nearRegions(16.6, 108.6, 200)).contains("44", "46", "48").doesNotContain("01", "56");
        // Gần Trường Sa: tỉnh quản lý (Khánh Hòa) dù đất liền ở xa.
        assertThat(territory.nearRegions(9.0, 112.5, 150)).containsExactly("56");
    }
}
