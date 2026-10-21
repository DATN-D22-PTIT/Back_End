package com.weather.simulation.dto.request;

import com.weather.simulation.constant.DataConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Bật / tắt nguồn dữ liệu (PUT /data/sources/{code}/status, ADMIN). */
public record SourceStatusRequest(
        @NotBlank(message = "{data.source.status.invalid}")
        @Pattern(regexp = DataConstants.SOURCE_ACTIVE + "|" + DataConstants.SOURCE_INACTIVE,
                message = "{data.source.status.invalid}")
        String status) {
}
