package com.weather.simulation.service;

import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.dto.response.EvaluationResponse;

/** Đánh giá phiên mô phỏng so với quan trắc thực tế (UC3.5). */
public interface EvaluationService {

    /**
     * So sánh kết quả các giờ ≤ hiện tại với observed_weather_history (HOURLY, theo meta.regionCode; xã dùng tỉnh cha), ghi
     * simulation_evaluations (thay lần đánh giá trước) và lưu tóm tắt vào phiên. Phiên chưa COMPLETED -> 409
     * simulation.session.notCompleted; không có quan trắc nào khớp -> 409 simulation.evaluation.no_observations.
     */
    EvaluationResponse evaluate(JwtUserPrincipal user, String sessionId);

    /** Tóm tắt đánh giá đã lưu; chưa đánh giá -> 404 simulation.evaluation.notFound. */
    EvaluationResponse get(JwtUserPrincipal user, String sessionId);
}
