package com.weather.simulation.config;

import com.weather.simulation.constant.AiEngineContract;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * RestClient gọi ra ngoài:
 * <ul>
 *     <li>{@code aiEngineRestClient}: ai-engine (POST /v1/simulate, /v1/models/reload), timeout đọc app.ai-engine.read-timeout.</li>
 *     <li>{@code aiEngineHealthRestClient}: ai-engine GET /health, timeout ngắn app.ai-engine.health-timeout.</li>
 *     <li>{@code loadBalancedRestClientBuilder}: {@link LoadBalanced} (Eureka) gọi endpoint nội bộ của service1 / service2.</li>
 * </ul>
 */
@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient aiEngineRestClient(AppProperties props) {
        AppProperties.AiEngine engine = props.getAiEngine();
        return engineBuilder(engine).requestFactory(factory(engine.getConnectTimeout(), engine.getReadTimeout())).build();
    }

    @Bean
    public RestClient aiEngineHealthRestClient(AppProperties props) {
        AppProperties.AiEngine engine = props.getAiEngine();
        Duration timeout = engine.getHealthTimeout();
        Duration connect = engine.getConnectTimeout().compareTo(timeout) <= 0 ? engine.getConnectTimeout() : timeout;
        return engineBuilder(engine).requestFactory(factory(connect, timeout)).build();
    }

    /** Builder có load balancer (host của URL là serviceId Eureka, vd. http://service1/internal/jobs). */
    @Bean
    @LoadBalanced
    public RestClient.Builder loadBalancedRestClientBuilder(AppProperties props) {
        AppProperties.Jobs jobs = props.getJobs();
        return RestClient.builder().requestFactory(factory(jobs.getConnectTimeout(), jobs.getReadTimeout()));
    }

    /** Base URL ai-engine + header X-Api-Key khi app.ai-engine.api-key khác rỗng. */
    private static RestClient.Builder engineBuilder(AppProperties.AiEngine engine) {
        RestClient.Builder builder = RestClient.builder().baseUrl(engine.getBaseUrl());
        if (engine.getApiKey() != null && !engine.getApiKey().isBlank()) {
            builder.defaultHeader(AiEngineContract.API_KEY_HEADER, engine.getApiKey());
        }
        return builder;
    }

    private static JdkClientHttpRequestFactory factory(Duration connectTimeout, Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
