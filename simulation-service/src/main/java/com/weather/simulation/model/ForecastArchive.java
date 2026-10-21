package com.weather.simulation.model;

import com.weather.simulation.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Bản lưu một lượt phát hành dự báo của tỉnh (collection forecast_archive, service2 ghi, chỉ đọc ở đây): series[chỉ số][i] là
 * giá trị tại startTime + i·stepHours giờ, i &lt; leadHours. Đơn vị như hourly_forecasts.metrics.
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

    private String regionCode;

    private Instant issuedAt;

    private String sourceType;

    private String sourceCode;

    private Instant startTime;

    private Integer stepHours;

    private Integer leadHours;

    private Map<String, List<Double>> series;

    /** Giá trị chỉ số {@code metric} tại {@code time}; ngoài khoảng / không có số liệu -> null. */
    public Double valueAt(String metric, Instant time) {
        if (startTime == null || series == null || time.isBefore(startTime)) {
            return null;
        }
        int step = stepHours == null || stepHours <= 0 ? 1 : stepHours;
        long hours = Duration.between(startTime, time).toHours();
        if (hours % step != 0) {
            return null;
        }
        long index = hours / step;
        List<Double> values = series.get(metric);
        if (values == null || index >= values.size() || (leadHours != null && index >= leadHours)) {
            return null;
        }
        return values.get((int) index);
    }

    /** true nếu bản lưu có mốc {@code time} (trong khoảng dự báo, đúng bước). */
    public boolean covers(Instant time) {
        if (startTime == null || time.isBefore(startTime)) {
            return false;
        }
        int step = stepHours == null || stepHours <= 0 ? 1 : stepHours;
        long hours = Duration.between(startTime, time).toHours();
        int lead = leadHours == null ? 0 : leadHours;
        return hours % step == 0 && hours / step < lead;
    }
}
