package com.weather.simulation.dto.request;

import com.weather.simulation.constant.DataConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/**
 * Yêu cầu xuất dữ liệu (POST /data/exports): dataset OBSERVATIONS | INGESTIONS | SIMULATION_RESULTS; regionCodes / from / to /
 * metrics lọc dữ liệu (null = mặc định); sessionId bắt buộc với SIMULATION_RESULTS.
 */
public record ExportRequest(
        @NotBlank(message = "{data.export.dataset.invalid}")
        @Pattern(regexp = DataConstants.DATASET_REGEX, message = "{data.export.dataset.invalid}")
        String dataset,
        @Size(max = 100, message = "{data.export.regions.tooMany}")
        List<String> regionCodes,
        Instant from,
        Instant to,
        List<String> metrics,
        String sessionId) {
}
