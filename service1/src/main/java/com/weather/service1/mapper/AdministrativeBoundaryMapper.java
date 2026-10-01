package com.weather.service1.mapper;

import com.weather.service1.component.UnitCatalog;
import com.weather.service1.constant.SearchCodes;
import com.weather.service1.dto.response.ReverseGeocodeResponse;
import com.weather.service1.dto.response.SearchResponse;
import com.weather.service1.dto.response.UnitDetailResponse;
import com.weather.service1.model.AdministrativeBoundary;
import com.weather.service1.util.GeoJsonUtils;
import com.weather.service1.util.TextUtils;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Chuyển đổi đơn vị hành chính: bản ghi administrative_boundaries ({@link AdministrativeBoundary}) và danh mục tĩnh
 * ({@link UnitCatalog.ProvinceInfo} / {@link UnitCatalog.CommuneInfo}) -> DTO trả về (chi tiết đơn vị, kết quả tìm kiếm,
 * tham chiếu tỉnh / xã của reverse geocode), và danh mục -> bản ghi để seed. Không đọc DB / danh mục: phía gọi truyền sẵn dữ liệu.
 */
@Component
public class AdministrativeBoundaryMapper {

    /**
     * Chi tiết tỉnh: ưu tiên trường của bản ghi DB {@code stored} (có thể null), thiếu thì lấy từ danh mục {@code fallback}
     * (có thể null, không được cùng null với stored). region luôn lấy theo danh mục.
     */
    public UnitDetailResponse toProvinceDetail(String code, AdministrativeBoundary stored, UnitCatalog.ProvinceInfo fallback) {
        AdministrativeBoundary d = orEmpty(stored);
        UnitCatalog.ProvinceInfo p = fallback;
        String name = text(d.getName(), p == null ? null : p.name());
        return new UnitDetailResponse(code, name, text(d.getFullName(), p == null ? name : p.fullName()),
                AdministrativeBoundary.LEVEL_PROVINCE,
                text(d.getUnitType(), p == null ? null : p.unitType()), null, null,
                num(d.getAreaKm2(), p == null ? null : p.areaKm2()),
                population(d.getPopulation(), p == null ? null : p.population()),
                text(d.getHeadquarters(), p == null ? null : p.headquarters()),
                strings(d.getMergedFrom(), p == null ? List.of() : p.mergedFrom()),
                p == null ? null : p.region(),
                bbox(d.getBbox(), p == null ? null : p.bbox()),
                centroid(d.getCentroid(), p == null ? null : new double[]{p.lon(), p.lat()}));
    }

    /** Mã tỉnh của xã: parentCode của bản ghi DB, thiếu thì theo danh mục. */
    public String parentCode(AdministrativeBoundary stored, UnitCatalog.CommuneInfo fallback) {
        return text(orEmpty(stored).getParentCode(), fallback == null ? null : fallback.provinceCode());
    }

    /**
     * Chi tiết xã: ưu tiên bản ghi DB {@code stored} (có thể null), thiếu thì theo danh mục {@code fallback} (có thể null);
     * {@code parent} là tỉnh của {@link #parentCode} trong danh mục (null nếu không có), cho parentName và region.
     */
    public UnitDetailResponse toCommuneDetail(String code, AdministrativeBoundary stored, UnitCatalog.CommuneInfo fallback,
                                              UnitCatalog.ProvinceInfo parent) {
        AdministrativeBoundary d = orEmpty(stored);
        UnitCatalog.CommuneInfo c = fallback;
        return new UnitDetailResponse(code, text(d.getName(), c == null ? null : c.name()),
                text(d.getFullName(), c == null ? null : c.fullName()), AdministrativeBoundary.LEVEL_COMMUNE,
                text(d.getUnitType(), c == null ? null : c.unitType()), parentCode(stored, fallback),
                parent == null ? null : parent.name(),
                num(d.getAreaKm2(), c == null ? null : c.areaKm2()), population(d.getPopulation(), null),
                text(d.getHeadquarters(), null), strings(d.getMergedFrom(), List.of()),
                parent == null ? null : parent.region(),
                bbox(d.getBbox(), c == null ? null : c.bbox()),
                centroid(d.getCentroid(), c == null ? null : new double[]{c.lon(), c.lat()}));
    }

    /** Mục tìm kiếm nội bộ của tỉnh (phụ đề = tên đầy đủ). */
    public SearchResponse.Item toSearchItem(UnitCatalog.ProvinceInfo p) {
        return new SearchResponse.Item("province:" + p.code(), SearchCodes.TYPE_PROVINCE, p.name(), p.fullName(), p.lat(), p.lon(),
                GeoJsonUtils.toList(p.bbox()), p.code(), null, SearchCodes.SOURCE_LOCAL);
    }

    /** Mục tìm kiếm nội bộ của xã (tên = tên đầy đủ, phụ đề = nhãn tỉnh, vd. "TP. Hà Nội"). */
    public SearchResponse.Item toSearchItem(UnitCatalog.CommuneInfo c, String provinceLabel) {
        return new SearchResponse.Item("commune:" + c.code(), SearchCodes.TYPE_COMMUNE, c.fullName(), provinceLabel,
                c.lat(), c.lon(), GeoJsonUtils.toList(c.bbox()), c.provinceCode(), c.code(), SearchCodes.SOURCE_LOCAL);
    }

    public ReverseGeocodeResponse.ProvinceRef toProvinceRef(UnitCatalog.ProvinceInfo p) {
        return new ReverseGeocodeResponse.ProvinceRef(p.code(), p.name());
    }

    public ReverseGeocodeResponse.CommuneRef toCommuneRef(UnitCatalog.CommuneInfo c) {
        return new ReverseGeocodeResponse.CommuneRef(c.code(), c.name(), c.fullName(), c.unitType());
    }

    /** Tỉnh trong danh mục + hình học PIP -> bản ghi administrative_boundaries để upsert. */
    public AdministrativeBoundary toProvinceBoundary(UnitCatalog.ProvinceInfo p, Map<String, Object> geometry, String source,
                                                     String sourceVersion, Instant effectiveFrom) {
        return AdministrativeBoundary.builder()
                .id(p.code())
                .geometry(geometry)
                .bbox(GeoJsonUtils.toList(p.bbox()))
                .centroid(new GeoJsonPoint(p.lon(), p.lat()))
                .level(AdministrativeBoundary.LEVEL_PROVINCE)
                .unitType(p.unitType())
                .parentCode(null)
                .fullName(p.fullName())
                .region(p.region())
                .effectiveFrom(effectiveFrom)
                .source(source)
                .sourceVersion(sourceVersion)
                .name(p.name())
                .searchName(TextUtils.toSearchName(p.name()))
                .areaKm2(p.areaKm2())
                .population(p.population())
                .headquarters(p.headquarters())
                .mergedFrom(p.mergedFrom())
                .build();
    }

    /** Xã trong danh mục + hình học PIP -> bản ghi administrative_boundaries để upsert (bbox null -> không ghi bbox). */
    public AdministrativeBoundary toCommuneBoundary(UnitCatalog.CommuneInfo c, Map<String, Object> geometry, String source,
                                                    String sourceVersion, Instant effectiveFrom) {
        return AdministrativeBoundary.builder()
                .id(c.code())
                .name(c.name())
                .fullName(c.fullName())
                .searchName(TextUtils.toSearchName(c.name()))
                .level(AdministrativeBoundary.LEVEL_COMMUNE)
                .unitType(c.unitType())
                .parentCode(c.provinceCode())
                .geometry(geometry)
                .centroid(new GeoJsonPoint(c.lon(), c.lat()))
                .areaKm2(c.areaKm2())
                .mergedFrom(List.of())
                .effectiveFrom(effectiveFrom)
                .source(source)
                .sourceVersion(sourceVersion)
                .bbox(GeoJsonUtils.toList(c.bbox()))
                .build();
    }

    private static AdministrativeBoundary orEmpty(AdministrativeBoundary stored) {
        // Không có bản ghi: mọi trường null -> dùng giá trị từ danh mục tĩnh.
        return stored != null ? stored : new AdministrativeBoundary();
    }

    private static String text(String value, String fallback) {
        return value != null && !value.isBlank() ? value : fallback;
    }

    private static Double num(Double value, Double fallback) {
        return value != null ? value : fallback;
    }

    private static Long population(Long value, Long fallback) {
        return value != null ? value : fallback;
    }

    private static List<String> strings(List<String> value, List<String> fallback) {
        return value != null ? value.stream().map(String::valueOf).toList() : fallback;
    }

    private static List<Double> bbox(List<Double> value, double[] fallback) {
        return value != null && value.size() == 4 ? List.copyOf(value) : GeoJsonUtils.toList(fallback);
    }

    private static List<Double> centroid(GeoJsonPoint value, double[] fallback) {
        if (value != null) {
            return List.of(value.getX(), value.getY());
        }
        return fallback == null ? null : List.of(fallback[0], fallback[1]);
    }
}
