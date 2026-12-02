package com.weather.chatbot.client.impl;

import com.weather.chatbot.client.WeatherPlatformClient;
import com.weather.chatbot.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Triển khai {@link WeatherPlatformClient} gọi qua Eureka bằng {@link RestClient} cân bằng tải.
 */
@Slf4j
@Component
public class WeatherPlatformClientImpl implements WeatherPlatformClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final AppProperties props;

    public WeatherPlatformClientImpl(RestClient.Builder loadBalancedRestClientBuilder, AppProperties props) {
        this.restClient = loadBalancedRestClientBuilder.build();
        this.props = props;
    }

    @Override
    public List<Map<String, Object>> searchLocations(String query, String bearerToken) {
        String url = props.getServices().getService2BaseUrl() + "/api/v1/locations/search?q={q}";
        Object data = getData(url, bearerToken, query);
        return asMapList(data);
    }

    @Override
    public Map<String, Object> getHourlyForecast(String locationId, int hours, String bearerToken) {
        String url = props.getServices().getService2BaseUrl()
                + "/api/v1/forecast/hourly?locationId={id}&hours={hours}";
        return asMap(getData(url, bearerToken, locationId, hours));
    }

    @Override
    public Map<String, Object> getDailyForecast(String locationId, int days, String bearerToken) {
        String url = props.getServices().getService2BaseUrl()
                + "/api/v1/forecast/daily?locationId={id}&days={days}";
        return asMap(getData(url, bearerToken, locationId, days));
    }

    @Override
    public Map<String, Object> getCompareYesterday(String locationId, String bearerToken) {
        return asMap(getData(props.getServices().getService2BaseUrl()
                + "/api/v1/forecast/compare-yesterday?locationId={id}", bearerToken, locationId));
    }

    @Override
    public Object getAirQuality(String regionCode, String bearerToken) {
        return getData(props.getServices().getService1BaseUrl() + "/api/v1/map/air-quality/{code}", bearerToken, regionCode);
    }

    @Override
    public Object getAdvisories(String bearerToken) {
        return getData(props.getServices().getService1BaseUrl() + "/api/v1/map/advisories", bearerToken);
    }

    @Override
    public Object getStorms(String bearerToken) {
        return getData(props.getServices().getService1BaseUrl() + "/api/v1/map/storms", bearerToken);
    }

    @Override
    public Object getFloods(String bearerToken) {
        return getData(props.getServices().getService1BaseUrl() + "/api/v1/map/floods", bearerToken);
    }

    @Override
    public List<Map<String, Object>> getSimulationParams(String bearerToken) {
        return asMapList(getData(props.getServices().getSimulationBaseUrl() + "/api/v1/simulation/params", bearerToken));
    }

    @Override
    public Map<String, Object> getSimulationLimits(String bearerToken) {
        return asMap(getData(props.getServices().getSimulationBaseUrl() + "/api/v1/simulation/limits", bearerToken));
    }

    @Override
    public Map<String, Object> createScenario(Map<String, Object> payload, String bearerToken) {
        String url = props.getServices().getSimulationBaseUrl() + "/api/v1/simulation/scenarios";
        Map<String, Object> wrapper = restClient.post()
                .uri(url)
                .header(HttpHeaders.AUTHORIZATION, normalizeBearer(bearerToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .body(MAP_TYPE);
        return asMap(unwrap(wrapper));
    }

    @Override
    public Map<String, Object> runScenario(String scenarioId, String note, String bearerToken) {
        String url = props.getServices().getSimulationBaseUrl()
                + "/api/v1/simulation/scenarios/{id}/runs";
        Map<String, Object> body = note == null
                ? Collections.emptyMap()
                : Map.of("note", note);
        Map<String, Object> wrapper = restClient.post()
                .uri(url, scenarioId)
                .header(HttpHeaders.AUTHORIZATION, normalizeBearer(bearerToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(MAP_TYPE);
        return asMap(unwrap(wrapper));
    }

    @Override
    public Map<String, Object> getSession(String sessionId, String bearerToken) {
        String url = props.getServices().getSimulationBaseUrl()
                + "/api/v1/simulation/sessions/{id}";
        return asMap(getData(url, bearerToken, sessionId));
    }

    @Override
    public List<Map<String, Object>> listRecentSessions(int size, String bearerToken) {
        String url = props.getServices().getSimulationBaseUrl()
                + "/api/v1/simulation/sessions?page=0&size={size}";
        Map<String, Object> page = asMap(getData(url, bearerToken, size));
        return asMapList(page.get("items"));
    }

    @Override
    public Map<String, Object> getSessionRegionResults(String sessionId, String regionCode, String bearerToken) {
        String url = props.getServices().getSimulationBaseUrl()
                + "/api/v1/simulation/sessions/{id}/results/{regionCode}";
        return asMap(getData(url, bearerToken, sessionId, regionCode));
    }

    @Override
    public Object getSessionResultsSnapshot(String sessionId, String bearerToken) {
        String url = props.getServices().getSimulationBaseUrl()
                + "/api/v1/simulation/sessions/{id}/results";
        return getData(url, bearerToken, sessionId);
    }

    private Object getData(String url, String bearerToken, Object... uriVars) {
        try {
            RestClient.RequestHeadersSpec<?> spec = uriVars.length == 0
                    ? restClient.get().uri(url)
                    : restClient.get().uri(url, uriVars);
            if (bearerToken != null && !bearerToken.isBlank()) {
                spec = spec.header(HttpHeaders.AUTHORIZATION, normalizeBearer(bearerToken));
            }
            spec = spec.header(HttpHeaders.ACCEPT_LANGUAGE, LocaleContextHolder.getLocale().toLanguageTag());
            Map<String, Object> wrapper = spec.retrieve().body(MAP_TYPE);
            return unwrap(wrapper);
        } catch (Exception ex) {
            log.warn("Lỗi gọi service nội bộ {}: {}", url, ex.getMessage());
            return null;
        }
    }

    private Object unwrap(Map<String, Object> wrapper) {
        return wrapper == null ? null : wrapper.get("data");
    }

    private String normalizeBearer(String token) {
        if (token == null) {
            return "";
        }
        return token.startsWith("Bearer ") ? token : "Bearer " + token;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object obj) {
        if (obj instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Collections.emptyMap();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asMapList(Object obj) {
        if (obj instanceof List<?> list) {
            return (List<Map<String, Object>>) list;
        }
        return Collections.emptyList();
    }
}
