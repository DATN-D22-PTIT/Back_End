package com.weather.simulation.constant;

import java.util.Set;

/** Trạng thái kịch bản / phiên mô phỏng, loại vùng của kịch bản, nguồn baseline (khớp validator weather_db). */
public final class SimulationStatuses {

    public static final String SCENARIO_READY = "READY";

    public static final String SESSION_QUEUED = "QUEUED";
    public static final String SESSION_RUNNING = "RUNNING";
    public static final String SESSION_COMPLETED = "COMPLETED";
    public static final String SESSION_FAILED = "FAILED";
    public static final String SESSION_CANCELLED = "CANCELLED";
    public static final Set<String> SESSION_ALL = Set.of(SESSION_QUEUED, SESSION_RUNNING, SESSION_COMPLETED, SESSION_FAILED,
            SESSION_CANCELLED);
    public static final Set<String> SESSION_ACTIVE = Set.of(SESSION_QUEUED, SESSION_RUNNING);

    public static final String AREA_PROVINCE = "PROVINCE";
    public static final String AREA_ZONE = "ZONE";
    public static final String AREA_CUSTOM = "CUSTOM";
    public static final Set<String> AREA_TYPES = Set.of(AREA_PROVINCE, AREA_ZONE, AREA_CUSTOM);

    /**
     * Cách áp điều chỉnh (gửi ai-engine): SHOCK = áp một lần vào trạng thái ban đầu rồi để model tự tiến triển; SUSTAINED =
     * duy trì điều chỉnh trong vùng kịch bản suốt thời gian mô phỏng.
     */
    public static final String MODE_SHOCK = "SHOCK";
    public static final String MODE_SUSTAINED = "SUSTAINED";

    /** Nguồn của một giờ baseline. */
    public static final String SOURCE_FORECAST = "FORECAST";
    public static final String SOURCE_FORECAST_ARCHIVE = "FORECAST_ARCHIVE";
    public static final String SOURCE_OBSERVED = "OBSERVED";

    /** Lý do không chạy được mô phỏng (GET /simulation/availability). */
    public static final String REASON_NO_MODEL = "NO_MODEL";
    public static final String REASON_ENGINE_DOWN = "ENGINE_DOWN";
    public static final String REASON_MODEL_NOT_LOADED = "MODEL_NOT_LOADED";

    /** Cấp đơn vị hành chính / độ chi tiết quan trắc. */
    public static final String LEVEL_PROVINCE = "PROVINCE";
    public static final String GRANULARITY_HOURLY = "HOURLY";
    public static final String GRANULARITY_DAILY = "DAILY";
    public static final Set<String> GRANULARITIES = Set.of(GRANULARITY_HOURLY, GRANULARITY_DAILY);

    /** Bước thời gian (giờ) gửi ai-engine. */
    public static final int STEP_HOURS = 1;

    /** Tiến độ phiên (0-100) ở từng bước. */
    public static final int PROGRESS_STARTED = 5;
    public static final int PROGRESS_BASELINE = 30;
    public static final int PROGRESS_ENGINE_DONE = 80;
    public static final int PROGRESS_DONE = 100;

    private SimulationStatuses() {
    }
}
