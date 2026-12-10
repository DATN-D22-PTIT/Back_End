package com.weather.simulation.constant;

/** Đường dẫn API của simulation-service (qua api-gateway: /api/v1/simulation/**, /api/v1/data/**). */
public final class ApiPaths {

    public static final String SIMULATION = "/api/v1/simulation";
    public static final String DATA = "/api/v1/data";

    public static final String SCENARIOS = SIMULATION + "/scenarios";
    public static final String SESSIONS = SIMULATION + "/sessions";
    public static final String EVENTS = SIMULATION + "/events";

    public static final String INGESTIONS = DATA + "/ingestions";
    public static final String OBSERVATIONS = DATA + "/observations";
    public static final String EXPORTS = DATA + "/exports";
    public static final String SOURCES = DATA + "/sources";
    public static final String MODELS = DATA + "/models";

    private ApiPaths() {
    }
}
