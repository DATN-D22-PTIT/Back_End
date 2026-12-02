package com.weather.chatbot.constant;

/** Trạng thái phiên mô phỏng do simulation-service trả về. */
public final class SessionStatus {

    public static final String RUNNING = "RUNNING";
    public static final String COMPLETED = "COMPLETED";
    public static final String FAILED = "FAILED";

    private SessionStatus() {
    }
}
