package com.weather.authen.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * RestClient cho API bên ngoài. Twilio chỉ được tạo khi app.sms.provider=twilio.
 */
@Configuration
public class HttpClientConfig {

    @Bean
    @ConditionalOnProperty(prefix = "app.sms", name = "provider", havingValue = "twilio")
    public RestClient twilioRestClient(AppProperties appProperties) {
        return RestClient.builder().baseUrl(appProperties.getSms().getTwilio().getBaseUrl()).build();
    }
}
