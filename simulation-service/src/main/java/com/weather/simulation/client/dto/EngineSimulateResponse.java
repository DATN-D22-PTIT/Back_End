package com.weather.simulation.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/** Phản hồi POST /v1/simulate của ai-engine: chuỗi giờ dự đoán của từng tỉnh. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineSimulateResponse(String modelVersionId, List<RegionResult> results) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RegionResult(String regionCode, List<EngineHourValues> hours) {
    }
}
