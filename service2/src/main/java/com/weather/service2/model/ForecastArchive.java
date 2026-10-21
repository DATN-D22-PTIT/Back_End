package com.weather.service2.model;

import com.weather.service2.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/**
 * Chuỗi dự báo giờ của MỘT lượt phát hành cho một tỉnh (collection forecast_archive), giữ lâu dài làm dữ liệu huấn luyện /
 * đánh giá AI (so dự báo Open-Meteo với quan trắc theo thời hạn dự báo). Duy nhất theo (regionCode, issuedAt).
 * <p>
 * Phần tử thứ i của mỗi mảng trong {@link #series} là giá trị tại {@code startTime + i * stepHours} giờ (i &lt; leadHours);
 * thiếu số liệu -> null. Đơn vị giống hệt {@code hourly_forecasts.metrics} (model/WeatherMetrics): °C, %, mm/giờ, m/s,
 * hPa (áp suất mực biển), độ, mã WMO.
 */
@Document(collection = MongoCollections.FORECAST_ARCHIVE)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ForecastArchive {

    @Id
    private ObjectId id;

    /** Mã tỉnh (2 chữ số). */
    private String regionCode;

    /** Thời điểm phát hành = issuedAt của lượt tương ứng trong hourly_forecasts. */
    private Instant issuedAt;

    /** EXTERNAL_API. */
    private String sourceType;

    /** OPEN_METEO. */
    private String sourceCode;

    /** Mốc đầu chuỗi: issuedAt làm tròn xuống giờ (thời hạn dự báo 0). */
    private Instant startTime;

    private Integer stepHours;

    /** Số phần tử mỗi mảng (≤ app.forecast.archive.max-lead-hours). */
    private Integer leadHours;

    private Series series;

    /** Phiên bản bộ chỉ số (constant/MetricsSchema). */
    private Integer metricsVersion;

    private Instant createdAt;

    /** Các chuỗi chỉ số, mỗi mảng dài leadHours. */
    public record Series(
            List<Double> temp,
            List<Double> humidity,
            List<Double> precipitation,
            List<Double> windSpeed,
            List<Double> pressure,
            List<Double> cloudCover,
            List<Double> dewPoint,
            List<Double> windDirection,
            List<Double> windGusts,
            List<Integer> weatherCode) {
    }
}
