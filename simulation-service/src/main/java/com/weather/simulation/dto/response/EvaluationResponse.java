package com.weather.simulation.dto.response;

import java.time.Instant;
import java.util.List;

/**
 * Đánh giá phiên mô phỏng so với quan trắc (UC3.5): độ phủ, sai số theo chỉ số (MAE, RMSE, bias = trung bình dự đoán −
 * thực tế, n = số cặp) cho toàn phiên và theo từng tỉnh.
 */
public record EvaluationResponse(Instant evaluatedAt, Coverage coverage, List<MetricStat> metrics,
                                 List<RegionEvaluation> byRegion) {

    public record Coverage(int hoursEvaluated, int hoursTotal, int regions) {
    }

    public record MetricStat(String metricType, Double mae, Double rmse, Double bias, int n) {
    }

    public record RegionEvaluation(String regionCode, String regionName, List<MetricStat> metrics) {
    }
}
