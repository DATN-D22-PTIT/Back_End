package com.weather.simulation.model;

import com.weather.simulation.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Kết quả mô phỏng của một tỉnh tại một giờ (collection simulation_results, unique (sessionId, forecastHour, regionCode)).
 * baselineMetrics / baselineSource = baseline đã gửi ai-engine trong lần chạy (ổn định cho so sánh về sau).
 */
@Document(collection = MongoCollections.SIMULATION_RESULTS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimulationResult {

    @Id
    private String id;

    private String sessionId;

    private String regionCode;

    private Instant forecastHour;

    private MetricValues predictedMetrics;

    private MetricValues baselineMetrics;

    /** Model tự tái hiện đợt thời tiết (chỉ phiên theo đợt thời tiết, dùng để so với thực tế). */
    private MetricValues replayMetrics;

    /** FORECAST | FORECAST_ARCHIVE | OBSERVED | null (không có baseline). */
    private String baselineSource;

    private Instant createdAt;
}
