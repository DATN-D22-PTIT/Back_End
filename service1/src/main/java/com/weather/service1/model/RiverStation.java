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

import java.time.Instant;

/**
 * Trạm sông (collection river_stations, _id = mã trạm trong app.flood.stations): thông tin trạm ($set mỗi lượt job theo cấu
 * hình) và ngưỡng lưu lượng P50 / P90 / P98 tính một lần từ app.flood.threshold-years năm lưu lượng ngày (job ngưỡng, $set
 * riêng), tính lại sau app.flood.threshold-refresh.
 * <p>Index: geo_river_station_location (2dsphere), ix_river_station_province (provinceCode).
 */
@Document(collection = MongoCollections.RIVER_STATIONS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RiverStation {

    @MongoId(FieldType.STRING)
    private String id;

    /** Nơi đặt trạm (vd. "Hà Nội"). */
    private String name;

    /** Tên sông (vd. "Hồng"). */
    private String river;

    private String provinceCode;

    /** Ô GloFAS đã dò (lưu lượng trung bình lớn nhất trong ±0,15° quanh điểm gốc). */
    private GeoJsonPoint location;

    /** Lưu lượng tham chiếu (m³/s) lúc dò ô, để đối chiếu. */
    private Double referenceDischarge;

    private Thresholds thresholds;

    private Instant updatedAt;

    /** Ngưỡng lưu lượng ngày (m³/s), khoảng dữ liệu đã dùng (yyyy-MM-dd), số ngày có số liệu và lúc tính. */
    public record Thresholds(Double p50, Double p90, Double p98, String from, String to, Integer days, Instant computedAt) {
    }
}
