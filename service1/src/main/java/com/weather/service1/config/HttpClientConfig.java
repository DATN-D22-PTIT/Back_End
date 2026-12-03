package com.weather.service1.config;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * RestClient cho từng nguồn bên ngoài (Open-Meteo, Open-Meteo Air Quality / Marine / Flood, GDACS, Photon, Nominatim,
 * OpenFreeMap), mỗi nguồn có timeout riêng.
 */
@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient openMeteoRestClient(AppProperties props) {
        return build(props.getWeather().getTimeout(), props.getWeather().getTimeout(), props.getGeo().getUserAgent());
    }

    @Bean
    public RestClient airQualityRestClient(AppProperties props) {
        AppProperties.AirQualityProps aq = props.getAirQuality();
        return build(aq.getConnectTimeout(), aq.getTimeout(), props.getGeo().getUserAgent());
    }

    @Bean
    public RestClient marineRestClient(AppProperties props) {
        AppProperties.MarineProps marine = props.getMarine();
        return build(marine.getConnectTimeout(), marine.getTimeout(), props.getGeo().getUserAgent());
    }

    @Bean
    public RestClient floodRestClient(AppProperties props) {
        AppProperties.FloodProps flood = props.getFlood();
        return build(flood.getConnectTimeout(), flood.getTimeout(), props.getGeo().getUserAgent());
    }

    @Bean
    public RestClient gdacsRestClient(AppProperties props) {
        AppProperties.StormProps storm = props.getStorm();
        return build(storm.getConnectTimeout(), storm.getTimeout(), props.getGeo().getUserAgent());
    }

    @Bean
    public RestClient newsRestClient(AppProperties props) {
        AppProperties.NewsProps news = props.getNews();
        return build(news.getConnectTimeout(), news.getTimeout(), props.getGeo().getUserAgent());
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

    /** Firebase Cloud Messaging (gửi thông báo đẩy) và endpoint lấy access token của Google. */
    @Bean
    public RestClient fcmRestClient(AppProperties props) {
        AppProperties.PushProps push = props.getNotification().getPush();
        return build(push.getConnectTimeout(), push.getTimeout(), props.getGeo().getUserAgent());
    }

    /**
     * Builder cho lời gọi service nội bộ qua Eureka (@LoadBalanced: host của URL là service id). Đây là bean RestClient.Builder
     * duy nhất của service1 (builder mặc định của Spring Boot lùi lại); client nguồn ngoài dùng RestClient.builder().
     */
    @Bean
    @LoadBalanced
    public RestClient.Builder loadBalancedRestClientBuilder(AppProperties props) {
        return RestClient.builder().defaultHeader(HttpHeaders.USER_AGENT, props.getGeo().getUserAgent());
    }

    @Bean
    public RestClient forecastServiceRestClient(@LoadBalanced RestClient.Builder loadBalanced, AppProperties props) {
        AppProperties.ForecastService fs = props.getAdvisory().getForecastService();
        return loadBalanced.clone()
                .requestFactory(factory(fs.getConnectTimeout(), fs.getTimeout()))
                .baseUrl(fs.getBaseUrl())
                .build();
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    private static RestClient build(Duration connectTimeout, Duration timeout, String userAgent) {
        return RestClient.builder()
                .requestFactory(factory(connectTimeout, timeout))
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .build();
    }

    private static JdkClientHttpRequestFactory factory(Duration connectTimeout, Duration timeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(min(connectTimeout == null ? timeout : connectTimeout, timeout))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(timeout);
        return factory;
    }
}
