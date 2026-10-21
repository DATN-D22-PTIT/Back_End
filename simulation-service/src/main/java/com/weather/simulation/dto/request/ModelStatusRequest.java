package com.weather.simulation.dto.request;

import com.weather.simulation.constant.DataConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Đổi trạng thái model (PUT /data/models/{id}/status, ADMIN): TESTING | DEPLOYED | RETIRED. */
public record ModelStatusRequest(
        @NotBlank(message = "{data.model.status.invalid}")
        @Pattern(regexp = DataConstants.MODEL_TESTING + "|" + DataConstants.MODEL_DEPLOYED + "|" + DataConstants.MODEL_RETIRED,
                message = "{data.model.status.invalid}")
        String status) {
}
