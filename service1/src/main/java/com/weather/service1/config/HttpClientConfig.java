package com.weather.service1.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * RestClient cho từng nguồn bên ngoài (Open-Meteo, Photon, Nominatim, OpenFreeMap), mỗi nguồn có timeout riêng.
 */
@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient openMeteoRestClient(AppProperties props) {
        return build(props.getWeather().getTimeout(), props.getWeather().getTimeout(), props.getGeo().getUserAgent());
    }

    @Bean
    public RestClient photonRestClient(AppProperties props) {
        AppProperties.Upstream photon = props.getGeo().getPhoton();
        return build(photon.getConnectTimeout(), photon.getTimeout(), props.getGeo().getUserAgent());
    }

    @Bean
    public RestClient nominatimRestClient(AppProperties props) {
        AppProperties.Upstream nominatim = props.getGeo().getNominatim();
        return build(nominatim.getConnectTimeout(), nominatim.getTimeout(), props.getGeo().getUserAgent());
    }

    @Bean
    public RestClient basemapRestClient(AppProperties props) {
        AppProperties.Basemap basemap = props.getMap().getBasemap();
        Duration timeout = basemap.getFetchTimeout();
        return build(min(basemap.getConnectTimeout(), timeout), timeout, props.getGeo().getUserAgent());
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    private static RestClient build(Duration connectTimeout, Duration timeout, String userAgent) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(min(connectTimeout == null ? timeout : connectTimeout, timeout))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(timeout);
        return RestClient.builder()
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .build();
    }
}
