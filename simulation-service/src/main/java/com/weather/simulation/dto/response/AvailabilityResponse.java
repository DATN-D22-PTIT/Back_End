package com.weather.simulation.dto.response;

/**
 * Có chạy được mô phỏng không: reason null khi available, ngược lại NO_MODEL | ENGINE_DOWN | MODEL_NOT_LOADED; model = model
 * sẽ dùng (null nếu không có); engineReachable = ai-engine trả lời /health.
 */
public record AvailabilityResponse(boolean available, String reason, ModelRef model, boolean engineReachable) {

    public record ModelRef(String id, String name, String version) {
    }
}
