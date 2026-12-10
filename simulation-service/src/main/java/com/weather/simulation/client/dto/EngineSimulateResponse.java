package com.weather.simulation.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Phản hồi POST /v1/simulate của ai-engine: chuỗi giờ dự đoán của từng tỉnh; replay (chỉ khi mô phỏng theo đợt thời tiết) =
 * model tự tái hiện đợt đó, để so với thực tế.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineSimulateResponse(String modelVersionId, List<RegionResult> results, List<RegionResult> replay) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RegionResult(String regionCode, List<EngineHourValues> hours) {
    }
}
