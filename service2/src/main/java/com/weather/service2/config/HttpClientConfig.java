package com.weather.service2.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * RestClient cho Open-Meteo (cả endpoint dự báo và archive) với timeout riêng.
 */
@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient openMeteoRestClient(AppProperties props) {
        AppProperties.Forecast f = props.getForecast();
        Duration timeout = f.getTimeout();
        Duration connect = f.getConnectTimeout() == null ? timeout
                : (f.getConnectTimeout().compareTo(timeout) <= 0 ? f.getConnectTimeout() : timeout);
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(connect)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(timeout);
        return RestClient.builder()
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.USER_AGENT, props.getLocations().getUserAgent())
                .build();
    }
}
