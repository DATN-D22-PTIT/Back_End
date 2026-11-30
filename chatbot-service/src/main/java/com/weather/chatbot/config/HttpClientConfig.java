package com.weather.chatbot.config;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/** Cấu hình RestClient gọi Ollama local và các service nội bộ qua Eureka. */
@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient ollamaRestClient(AppProperties props) {
        AppProperties.Ollama ollama = props.getOllama();
        return RestClient.builder()
                .baseUrl(ollama.getBaseUrl())
                .requestFactory(factory(ollama.getConnectTimeout(), ollama.getReadTimeout()))
                .build();
    }

    @Bean
    public RestClient llmRestClient(AppProperties props) {
        AppProperties.Llm llm = props.getLlm();
        return RestClient.builder()
                .baseUrl(llm.getBaseUrl())
                // Một số nhà cung cấp (Groq) chặn User-Agent mặc định của thư viện HTTP.
                .defaultHeader(HttpHeaders.USER_AGENT, "weathertwin-chatbot/1.0")
                .requestFactory(factory(llm.getConnectTimeout(), llm.getReadTimeout()))
                .build();
    }

    @Bean
    @LoadBalanced
    public RestClient.Builder loadBalancedRestClientBuilder(AppProperties props) {
        AppProperties.Services svc = props.getServices();
        return RestClient.builder().requestFactory(factory(svc.getConnectTimeout(), svc.getReadTimeout()));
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
