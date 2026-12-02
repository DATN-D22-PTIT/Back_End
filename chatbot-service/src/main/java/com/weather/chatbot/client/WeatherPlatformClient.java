package com.weather.chatbot.client;

import java.util.List;
import java.util.Map;

/**
 * Client gọi các microservice nội bộ (service1, service2, simulation-service) bằng JWT của chính người dùng.
 */
public interface WeatherPlatformClient {

    List<Map<String, Object>> searchLocations(String query, String bearerToken);

    Map<String, Object> getHourlyForecast(String locationId, int hours, String bearerToken);

    Map<String, Object> getDailyForecast(String locationId, int days, String bearerToken);

    Object getAirQuality(String regionCode, String bearerToken);

    /** So sánh hôm nay với hôm qua (GET /forecast/compare-yesterday). */
    Map<String, Object> getCompareYesterday(String locationId, String bearerToken);

    Object getAdvisories(String bearerToken);

    Object getStorms(String bearerToken);

    Object getFloods(String bearerToken);

    /** Danh sách tham số mô phỏng và khoảng giá trị (GET /simulation/params). */
    List<Map<String, Object>> getSimulationParams(String bearerToken);

    /** Giới hạn kịch bản (GET /simulation/limits). */
    Map<String, Object> getSimulationLimits(String bearerToken);

    Map<String, Object> createScenario(Map<String, Object> payload, String bearerToken);

    Map<String, Object> runScenario(String scenarioId, String note, String bearerToken);

    Map<String, Object> getSession(String sessionId, String bearerToken);

    List<Map<String, Object>> listRecentSessions(int size, String bearerToken);

    Map<String, Object> getSessionRegionResults(String sessionId, String regionCode, String bearerToken);

    Object getSessionResultsSnapshot(String sessionId, String bearerToken);
}
