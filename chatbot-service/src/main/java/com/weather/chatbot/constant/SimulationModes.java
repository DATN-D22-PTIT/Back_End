package com.weather.chatbot.constant;

/** Cách áp điều chỉnh của kịch bản mô phỏng (trường mode của simulation-service). */
public final class SimulationModes {

    /** Áp điều chỉnh một lần vào trạng thái ban đầu (mặc định). */
    public static final String SHOCK = "SHOCK";
    /** Duy trì điều chỉnh trong vùng kịch bản suốt thời gian mô phỏng. */
    public static final String SUSTAINED = "SUSTAINED";

    private SimulationModes() {
    }
}
