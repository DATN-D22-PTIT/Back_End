package com.weather.service1.boundary;

import com.weather.commons.exception.AppException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Chi tiết một đơn vị hành chính (không kèm hình học đầy đủ), đọc từ administrative_boundaries,
 * thiếu trường nào thì bổ sung từ danh mục tĩnh.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BoundaryService {

    private static final Pattern CODE = Pattern.compile("^[0-9]{2}([0-9]{3})?$");

    private final MongoTemplate mongo;
    private final UnitCatalog catalog;

    public UnitDetail detail(String code) {
        if (code == null || !CODE.matcher(code).matches()) {
            throw AppException.notFound("Không tìm thấy đơn vị hành chính " + code);
        }
        Document doc = null;
        try {
            doc = mongo.getCollection(GeoSeeder.BOUNDARIES).find(new Document("_id", code))
                    .projection(new Document("geometry", 0)).first();
        } catch (RuntimeException e) {
            log.warn("Không đọc được administrative_boundaries {}: {}", code, e.getMessage());
        }
        boolean province = code.length() == 2;
        if (province) {
            UnitCatalog.ProvinceInfo p = catalog.province(code).orElse(null);
            if (doc == null && p == null) {
                throw AppException.notFound("Không tìm thấy tỉnh/thành phố " + code);
            }
            String name = str(doc, "name", p == null ? null : p.name());
            return new UnitDetail(code, name, str(doc, "fullName", p == null ? name : p.fullName()), "PROVINCE",
                    str(doc, "unitType", p == null ? null : p.unitType()), null, null,
                    num(doc, "areaKm2", p == null ? null : p.areaKm2()),
                    population(doc, p == null ? null : p.population()),
                    str(doc, "headquarters", p == null ? null : p.headquarters()),
                    strings(doc, "mergedFrom", p == null ? List.of() : p.mergedFrom()),
                    p == null ? null : p.region(),
                    bbox(doc, p == null ? null : p.bbox()),
                    centroid(doc, p == null ? null : new double[]{p.lon(), p.lat()}));
        }
        UnitCatalog.CommuneInfo c = catalog.commune(code).orElse(null);
        if (doc == null && c == null) {
            throw AppException.notFound("Không tìm thấy xã/phường " + code);
        }
        String parentCode = str(doc, "parentCode", c == null ? null : c.provinceCode());
        String parentName = catalog.province(parentCode).map(UnitCatalog.ProvinceInfo::name).orElse(null);
        return new UnitDetail(code, str(doc, "name", c == null ? null : c.name()),
                str(doc, "fullName", c == null ? null : c.fullName()), "COMMUNE",
                str(doc, "unitType", c == null ? null : c.unitType()), parentCode, parentName,
                num(doc, "areaKm2", c == null ? null : c.areaKm2()), population(doc, null),
                str(doc, "headquarters", null), strings(doc, "mergedFrom", List.of()),
                catalog.province(parentCode).map(UnitCatalog.ProvinceInfo::region).orElse(null),
                bbox(doc, c == null ? null : c.bbox()),
                centroid(doc, c == null ? null : new double[]{c.lon(), c.lat()}));
    }

    private static String str(Document d, String key, String fallback) {
        Object v = d == null ? null : d.get(key);
        return v instanceof String s && !s.isBlank() ? s : fallback;
    }

    private static Double num(Document d, String key, Double fallback) {
        Object v = d == null ? null : d.get(key);
        return v instanceof Number n ? n.doubleValue() : fallback;
    }

    private static Long population(Document d, Long fallback) {
        Object v = d == null ? null : d.get("population");
        return v instanceof Number n ? Long.valueOf(n.longValue()) : fallback;
    }

    private static List<String> strings(Document d, String key, List<String> fallback) {
        Object v = d == null ? null : d.get(key);
        if (v instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return fallback;
    }

    private static List<Double> bbox(Document d, double[] fallback) {
        Object v = d == null ? null : d.get("bbox");
        if (v instanceof List<?> list && list.size() == 4) {
            return list.stream().map(o -> ((Number) o).doubleValue()).toList();
        }
        return fallback == null ? null : java.util.Arrays.stream(fallback).boxed().toList();
    }

    private static List<Double> centroid(Document d, double[] fallback) {
        Object v = d == null ? null : d.get("centroid");
        if (v instanceof Document c && c.get("coordinates") instanceof List<?> coords && coords.size() >= 2) {
            return List.of(((Number) coords.get(0)).doubleValue(), ((Number) coords.get(1)).doubleValue());
        }
        return fallback == null ? null : List.of(fallback[0], fallback[1]);
    }

    /** Chi tiết đơn vị hành chính. bbox = [minLon, minLat, maxLon, maxLat], centroid = [lon, lat]. */
    public record UnitDetail(String code, String name, String fullName, String level, String unitType,
                             String parentCode, String parentName, Double areaKm2, Long population,
                             String headquarters, List<String> mergedFrom, String region,
                             List<Double> bbox, List<Double> centroid) {
    }
}
