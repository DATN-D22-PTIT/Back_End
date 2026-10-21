package com.weather.simulation.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.simulation.client.dto.JobRunResult;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.exception.JobTriggerException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Gọi endpoint chạy job nội bộ của service sở hữu nguồn dữ liệu (hợp đồng 2.4): POST http://&lt;serviceId&gt;{base-path}/
 * {sourceCode}/run qua Eureka ({@link LoadBalanced}), chuyển tiếp header Authorization của người gọi (ADMIN). Endpoint
 * /internal/** không đi qua api-gateway.
 */
@Slf4j
@Component
public class JobTriggerClient {

    private final RestClient http;
    private final ObjectMapper mapper;
    private final AppProperties.Jobs props;

    public JobTriggerClient(@LoadBalanced RestClient.Builder builder, ObjectMapper mapper, AppProperties properties) {
        this.http = builder.build();
        this.mapper = mapper;
        this.props = properties.getJobs();
    }

    /**
     * Yêu cầu service {@code serviceId} chạy job của nguồn {@code sourceCode}.
     *
     * @throws JobTriggerException UNSUPPORTED (404), FORBIDDEN (401 / 403), FAILED (service không chạy / lỗi khác)
     */
    public JobRunResult run(String serviceId, String sourceCode, String authorization) {
        String url = "http://" + serviceId + props.getBasePath() + "/" + sourceCode + "/run";
        try {
            RestClient.RequestBodySpec request = http.post().uri(url);
            if (authorization != null) {
                request = request.header(HttpHeaders.AUTHORIZATION, authorization);
            }
            String body = request.retrieve().body(String.class);
            return parse(body, sourceCode);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status == HttpStatus.NOT_FOUND.value()) {
                throw new JobTriggerException(JobTriggerException.Kind.UNSUPPORTED,
                        serviceId + " không có job cho nguồn " + sourceCode, e);
            }
            if (status == HttpStatus.UNAUTHORIZED.value() || status == HttpStatus.FORBIDDEN.value()) {
                throw new JobTriggerException(JobTriggerException.Kind.FORBIDDEN, serviceId + " từ chối token (" + status + ")", e);
            }
            throw new JobTriggerException(JobTriggerException.Kind.FAILED, serviceId + " trả " + status, e);
        } catch (RuntimeException e) {
            // Không kết nối được, không có instance trên Eureka (IllegalStateException của load balancer)...
            log.warn("Không gọi được {} để chạy job {}: {}", serviceId, sourceCode, e.toString());
            throw new JobTriggerException(JobTriggerException.Kind.FAILED, serviceId + " không phản hồi", e);
        }
    }

    private JobRunResult parse(String body, String sourceCode) {
        try {
            JsonNode data = mapper.readTree(body == null ? "{}" : body).path("data");
            String code = data.hasNonNull("sourceCode") ? data.get("sourceCode").asText() : sourceCode;
            boolean started = !data.has("started") || data.get("started").asBoolean(true);
            return new JobRunResult(code, started);
        } catch (JsonProcessingException e) {
            return new JobRunResult(sourceCode, true);
        }
    }
}
