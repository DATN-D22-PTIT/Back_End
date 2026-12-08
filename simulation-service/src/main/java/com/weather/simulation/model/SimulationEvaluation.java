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
 * Một cặp dự đoán / quan trắc của một chỉ số (collection simulation_evaluations, unique (sessionId, regionCode, evalTime,
 * metricType)); error = predictedValue − actualValue. baselineValue / baselineError = dự báo gốc (baseline đã lưu khi chạy)
 * và baselineValue − actualValue, chỉ có khi baseline của giờ đó là dự báo (FORECAST / FORECAST_ARCHIVE), không phải quan
 * trắc, để so sai số của mô phỏng với sai số của dự báo gốc trên cùng giờ / tỉnh.
 */
@Document(collection = MongoCollections.SIMULATION_EVALUATIONS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimulationEvaluation {

    @Id
    private String id;

    private String sessionId;

    private String regionCode;

    private Instant evalTime;

    private String metricType;

    private Double predictedValue;

    private Double actualValue;

    private Double error;

    private Double baselineValue;

    private Double baselineError;

    private Instant createdAt;
}
