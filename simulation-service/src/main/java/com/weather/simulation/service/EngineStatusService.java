package com.weather.simulation.service;

import com.weather.simulation.client.dto.EngineHealth;

/** Trạng thái ai-engine (GET /health) có cache ngắn (app.ai-engine.health-cache-ttl) để không gọi engine ở mỗi request. */
public interface EngineStatusService {

    /** Trạng thái trong cache (gọi lại engine khi cache quá hạn). Không ném lỗi: engine không chạy -> reachable=false. */
    EngineHealth current();

    /** Gọi engine ngay, cập nhật cache. */
    EngineHealth refresh();

    /** Bỏ cache (sau khi đổi trạng thái model / nạp lại). */
    void invalidate();
}
