package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;
import java.util.List;

/**
 * Dự báo biển của một điểm (collection marine_forecasts, _id = mã điểm trong app.marine.points): job biển 3 giờ ghi đè cả bản
 * ghi (app.marine.forecast-days ngày theo giờ + theo ngày). Tự xóa khi issuedAt quá 2 ngày (TTL: job ngừng thì không trả số
 * liệu biển quá cũ). Đơn vị: sóng m, chu kỳ s, hướng độ (hướng sóng tới từ), nhiệt độ nước °C, dòng chảy m/s (hướng dòng chảy
 * đi tới), mực nước m (so với mực nước biển trung bình, gồm thủy triều).
 * <p>Index: ix_marine_province (provinceCode), ttl_marine_issued (issuedAt).
 */
@Document(collection = MongoCollections.MARINE_FORECASTS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MarineForecast {

    public static final String KIND_COAST = "COAST";
    public static final String KIND_SEA = "SEA";

    @MongoId(FieldType.STRING)
    private String id;

    /** Mã tỉnh của điểm ngoài khơi (COAST) / tỉnh quản lý đảo (SEA), null với vùng biển mở. */
    private String provinceCode;

    /** {@link #KIND_COAST} | {@link #KIND_SEA}. */
    private String kind;

    /** Tọa độ đã cấu hình. */
    private double lat;

    private double lon;

    /** Ô lưới mô hình sóng Open-Meteo thực sự dùng. */
    private Double gridLat;

    private Double gridLon;

    private Instant issuedAt;

    private List<Hour> hourly;

    private List<Day> daily;

    /** Một giờ dự báo (mốc đầu giờ); trường null = nguồn không có số liệu. */
    public record Hour(Instant time, Double waveHeight, Double waveDirection, Double wavePeriod, Double windWaveHeight,
                       Double swellWaveHeight, Double swellWaveDirection, Double swellWavePeriod,
                       Double seaSurfaceTemperature, Double currentVelocity, Double currentDirection, Double seaLevel) {
    }

    /** Một ngày (yyyy-MM-dd giờ địa phương): sóng lớn nhất, hướng sóng chủ đạo, chu kỳ lớn nhất. */
    public record Day(String date, Double waveHeightMax, Double waveDirectionDominant, Double wavePeriodMax) {
    }
}
