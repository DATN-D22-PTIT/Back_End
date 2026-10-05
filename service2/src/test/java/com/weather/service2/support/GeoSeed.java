package com.weather.service2.support;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;
import java.util.Map;

/** Dữ liệu ranh giới tối thiểu cho test: tỉnh Hà Nội (01) + phường Ba Đình (00004). */
public final class GeoSeed {

    public static final String PROVINCE = "01";
    public static final String COMMUNE = "00004";

    private GeoSeed() {
    }

    /** Xóa document hiện có (giữ nguyên index 2dsphere) rồi chèn lại. */
    public static void seed(MongoTemplate mongo) {
        var collection = mongo.getCollection("administrative_boundaries");
        collection.deleteMany(new Document());
        collection.insertOne(province());
        collection.insertOne(commune());
    }

    private static Document province() {
        return boundary(PROVINCE, "Hà Nội", "ha noi", "Thành phố Hà Nội", "PROVINCE", "Thành phố",
                null, List.of(List.of(105.2, 20.5), List.of(106.0, 20.5), List.of(106.0, 21.4), List.of(105.2, 21.4)),
                105.6, 21.0);
    }

    private static Document commune() {
        return boundary(COMMUNE, "Ba Đình", "ba dinh", "Phường Ba Đình", "COMMUNE", "Phường",
                PROVINCE, List.of(List.of(105.80, 21.00), List.of(105.87, 21.00), List.of(105.87, 21.06), List.of(105.80, 21.06)),
                105.84, 21.03);
    }

    private static Document boundary(String id, String name, String searchName, String fullName, String level,
                                     String unitType, String parentCode, List<List<Double>> ring, double lon, double lat) {
        List<List<Double>> closed = new java.util.ArrayList<>(ring);
        closed.add(ring.get(0));
        Map<String, Object> geometry = Map.of("type", "Polygon", "coordinates", List.of(closed));
        Map<String, Object> centroid = Map.of("type", "Point", "coordinates", List.of(lon, lat));
        return new Document("_id", id)
                .append("name", name)
                .append("searchName", searchName)
                .append("fullName", fullName)
                .append("level", level)
                .append("unitType", unitType)
                .append("parentCode", parentCode)
                .append("geometry", geometry)
                .append("centroid", centroid)
                .append("bbox", List.of(105.2, 20.5, 106.0, 21.4));
    }
}
