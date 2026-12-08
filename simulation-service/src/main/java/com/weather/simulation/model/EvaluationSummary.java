package com.weather.simulation.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.List;

/**
 * Tóm tắt đánh giá một phiên mô phỏng so với quan trắc (nhúng trong simulation_sessions.evaluation): độ phủ, sai số theo
 * chỉ số (MAE, RMSE, bias = trung bình dự đoán − thực tế) cho toàn phiên và theo từng tỉnh. baseline* = cùng các đại lượng
 * của dự báo gốc, chỉ tính trên các cặp có baseline là dự báo (baselineN cặp).
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EvaluationSummary {

    private Instant evaluatedAt;

    /** Số giờ (≤ thời điểm đánh giá) có ít nhất một quan trắc khớp. */
    private Integer hoursEvaluated;

    /** Tổng số giờ của phiên. */
    private Integer hoursTotal;

    /** Số tỉnh có ít nhất một quan trắc khớp. */
    private Integer regions;

    private List<MetricStat> metrics;

    private List<RegionStat> byRegion;

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MetricStat {
        private String metricType;
        private Double mae;
        private Double rmse;
        private Double bias;
        private Integer n;
        private Double baselineMae;
        private Double baselineRmse;
        private Double baselineBias;
        private Integer baselineN;
    }

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RegionStat {
        private String regionCode;
        private List<MetricStat> metrics;
    }
}
