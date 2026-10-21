package com.weather.simulation.dto.request;

import jakarta.validation.constraints.Size;

/** Ghi chú của phiên (PUT /simulation/sessions/{id}/note); null / rỗng = xóa ghi chú. */
public record SessionNoteRequest(
        @Size(max = 1000, message = "{simulation.note.tooLong}")
        String note) {
}
