package com.weather.service1.geo.reverse;

import com.weather.service1.boundary.GeoSeeder;
import com.weather.service1.boundary.SpecialZones;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Xác định đơn vị hành chính chứa một điểm: vùng đặc khu Hoàng Sa / Trường Sa trước (kể cả trên biển),
 * rồi $geoIntersects trên administrative_boundaries (xã trước, không có thì tỉnh).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminLookup {

    private final MongoTemplate mongo;
    private final SpecialZones zones;

    public Optional<Hit> locate(double lon, double lat) {
        Optional<SpecialZones.Zone> zone = zones.find(lon, lat);
        if (zone.isPresent()) {
            return Optional.of(new Hit(zone.get(), zone.get().provinceCode(), zone.get().communeCode()));
        }
        Document point = new Document("type", "Point").append("coordinates", List.of(lon, lat));
        Document intersects = new Document("$geoIntersects", new Document("$geometry", point));
        var coll = mongo.getCollection(GeoSeeder.BOUNDARIES);
        // Ranh giới đơn giản hóa có thể chồng lấn nhẹ: lấy kết quả đầu tiên.
        Document commune = coll.find(new Document("level", "COMMUNE").append("geometry", intersects))
                .projection(new Document("_id", 1).append("parentCode", 1)).limit(1).first();
        if (commune != null) {
            return Optional.of(new Hit(null, commune.getString("parentCode"), commune.getString("_id")));
        }
        Document province = coll.find(new Document("level", "PROVINCE").append("geometry", intersects))
                .projection(new Document("_id", 1)).limit(1).first();
        if (province != null) {
            return Optional.of(new Hit(null, province.getString("_id"), null));
        }
        return Optional.empty();
    }

    /**
     * Xã gần nhất (khoảng cách tới ranh giới, không phải tới tâm) trong bán kính maxMeters — dùng cho điểm trên vùng biển
     * ven bờ / vịnh mà ranh giới đơn giản hóa không phủ tới. Phía gọi phải tự loại điểm thuộc lãnh thổ nước khác.
     */
    public Optional<Hit> nearestCommune(double lon, double lat, double maxMeters) {
        Document point = new Document("type", "Point").append("coordinates", List.of(lon, lat));
        Document near = new Document("$near", new Document("$geometry", point).append("$maxDistance", maxMeters));
        Document commune = mongo.getCollection(GeoSeeder.BOUNDARIES)
                .find(new Document("level", "COMMUNE").append("geometry", near))
                .projection(new Document("_id", 1).append("parentCode", 1)).limit(1).first();
        return commune == null ? Optional.empty()
                : Optional.of(new Hit(null, commune.getString("parentCode"), commune.getString("_id")));
    }

    /** zone != null khi điểm nằm trong vùng đặc khu. communeCode có thể null (chỉ trúng tỉnh). */
    public record Hit(SpecialZones.Zone zone, String provinceCode, String communeCode) {
    }
}
