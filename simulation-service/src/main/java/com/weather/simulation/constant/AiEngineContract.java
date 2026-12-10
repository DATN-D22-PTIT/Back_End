package com.weather.simulation.constant;

/** Hợp đồng HTTP với ai-engine (đường dẫn, header, mã lỗi) - xem ai-engine/README.md. */
public final class AiEngineContract {

    public static final String HEALTH_PATH = "/health";
    public static final String SIMULATE_PATH = "/v1/simulate";
    public static final String EVENTS_PATH = "/v1/events";
    public static final String RELOAD_PATH = "/v1/models/reload";
    /** Header khóa API, chỉ gửi khi app.ai-engine.api-key khác rỗng (engine đặt AI_ENGINE_API_KEY). */
    public static final String API_KEY_HEADER = "X-Api-Key";
    /** Mã lỗi engine trả (503) khi không có model phù hợp đã nạp. */
    public static final String MODEL_UNAVAILABLE_CODE = "model.unavailable";

    private AiEngineContract() {
    }
}
