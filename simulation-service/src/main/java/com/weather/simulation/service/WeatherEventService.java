package com.weather.simulation.service;

import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.dto.request.EventRunRequest;
import com.weather.simulation.dto.response.EventCatalogResponse;
import com.weather.simulation.dto.response.SessionResponse;

/** Mô phỏng trên các đợt thời tiết có thật: đổi độ mạnh của khối không khí phía Bắc rồi so với diễn biến thực tế. */
public interface WeatherEventService {

    /** Các đợt ai-engine đang có và khoảng độ mạnh; không gọi được ai-engine -> 503 simulation.engine.unavailable. */
    EventCatalogResponse list();

    /**
     * Chạy một đợt với độ mạnh đã chọn. Dùng lại kịch bản cùng đợt, cùng độ mạnh của người gọi nếu đã có. Đợt không tồn tại ->
     * 404 simulation.event.notFound; độ mạnh ngoài khoảng -> 400 simulation.event.strength.outOfRange.
     */
    SessionResponse run(JwtUserPrincipal user, String eventId, EventRunRequest request);
}
