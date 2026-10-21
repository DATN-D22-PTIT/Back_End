package com.weather.simulation.service;

import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.dto.request.RunRequest;
import com.weather.simulation.dto.response.AvailabilityResponse;
import com.weather.simulation.dto.response.SessionResponse;

/**
 * Chạy mô phỏng qua ai-engine. Không có model baseline / dự phòng: chưa có model SIMULATION dùng được thì không chạy.
 */
public interface SimulationRunService {

    /**
     * Có chạy được không: model = {@code modelVersionId} (phải có purpose SIMULATION) hoặc bản SIMULATION đang DEPLOYED;
     * engine = GET /health (cache ngắn) và model phải nằm trong loadedModels.
     */
    AvailabilityResponse availability(String modelVersionId);

    /**
     * Tạo phiên QUEUED cho kịch bản và chạy nền. Không có model -> 409 simulation.model.unavailable; engine không chạy /
     * chưa nạp model -> 503 simulation.engine.unavailable; hàng đợi đầy -> 503 simulation.queue.full (không tạo phiên).
     */
    SessionResponse run(JwtUserPrincipal user, String scenarioId, RunRequest request);
}
