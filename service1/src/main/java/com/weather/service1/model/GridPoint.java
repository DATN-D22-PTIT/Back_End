package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

/**
 * Một điểm lưới thời tiết (collection grid_points, _id = "lat,lon"). sea = dùng cell_selection=sea;
 * communeCode chỉ có với điểm đặc khu (không có thì không ghi khóa).
 * <p>Index (config/MongoIndexInitializer): geo_grid_location (2dsphere), ix_grid_region.
 */
@Document(collection = MongoCollections.GRID_POINTS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GridPoint {

    public static final String CELL_LAND = "land";
    public static final String CELL_SEA = "sea";

    /** "lat,lon" (số không có số 0 thừa). */
    @MongoId(FieldType.STRING)
    private String id;

    private GeoJsonPoint location;

    /** Mã tỉnh chứa điểm. */
    private String regionCode;

    /** {@link #CELL_LAND} | {@link #CELL_SEA}. */
    private String cellSelection;

    private String communeCode;

    public static GridPoint of(String id, double lat, double lon, String regionCode, boolean sea, String communeCode) {
        return new GridPoint(id, new GeoJsonPoint(lon, lat), regionCode, sea ? CELL_SEA : CELL_LAND, communeCode);
    }

    // Tên method không theo kiểu getter (getX / isX) để không bị coi là thuộc tính lưu trữ.

    public double lat() {
        return location.getY();
    }

    public double lon() {
        return location.getX();
    }

    public boolean sea() {
        return CELL_SEA.equals(cellSelection);
    }
}
