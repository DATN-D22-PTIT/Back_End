package com.weather.service1.component;

import com.weather.service1.model.AdministrativeBoundary;
import com.weather.service1.repository.AdministrativeBoundaryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Xác định đơn vị hành chính chứa một điểm: vùng đặc khu Hoàng Sa / Trường Sa trước (kể cả trên biển),
 * rồi $geoIntersects trên administrative_boundaries (xã trước, không có thì tỉnh).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminLookup {

    private final AdministrativeBoundaryRepository boundaryRepository;
    private final SpecialZones zones;

    public Optional<Hit> locate(double lon, double lat) {
        Optional<SpecialZones.Zone> zone = zones.find(lon, lat);
        if (zone.isPresent()) {
            return Optional.of(new Hit(zone.get(), zone.get().provinceCode(), zone.get().communeCode()));
        }
        GeoJsonPoint point = new GeoJsonPoint(lon, lat);
        // Ranh giới đơn giản hóa có thể chồng lấn nhẹ: lấy kết quả đầu tiên.
        Optional<AdministrativeBoundary> commune = boundaryRepository.findFirstIntersecting(AdministrativeBoundary.LEVEL_COMMUNE, point);
        if (commune.isPresent()) {
            return Optional.of(new Hit(null, commune.get().getParentCode(), commune.get().getId()));
        }
        return boundaryRepository.findFirstIntersecting(AdministrativeBoundary.LEVEL_PROVINCE, point)
                .map(province -> new Hit(null, province.getId(), null));
    }

    /**
     * Xã gần nhất (khoảng cách tới ranh giới, không phải tới tâm) trong bán kính maxMeters, kèm khoảng cách — dùng cho điểm
     * trên vùng biển ven bờ / vịnh mà ranh giới đơn giản hóa không phủ tới. Phía gọi phải tự loại điểm thuộc lãnh thổ
     * / vùng biển nước khác.
     */
    public Optional<Nearby> nearestCommune(double lon, double lat, double maxMeters) {
        return boundaryRepository.findNearest(AdministrativeBoundary.LEVEL_COMMUNE, new GeoJsonPoint(lon, lat), maxMeters)
                .map(c -> new Nearby(new Hit(null, c.parentCode(), c.code()), c.distanceMeters()));
    }

    /** zone != null khi điểm nằm trong vùng đặc khu. communeCode có thể null (chỉ trúng tỉnh). */
    public record Hit(SpecialZones.Zone zone, String provinceCode, String communeCode) {
    }

    /** Xã gần nhất và khoảng cách (m) từ điểm tới ranh giới xã. */
    public record Nearby(Hit hit, double distanceMeters) {
    }
}
