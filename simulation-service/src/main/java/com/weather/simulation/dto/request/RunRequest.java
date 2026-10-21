package com.weather.simulation.dto.request;

import jakarta.validation.constraints.Size;

/** Chạy kịch bản (POST /simulation/scenarios/{id}/runs): modelVersionId null = model SIMULATION đang triển khai. */
public record RunRequest(
        String modelVersionId,
        @Size(max = 1000, message = "{simulation.note.tooLong}")
        String note) {
}
