package com.weather.chatbot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * chatbot-service: trợ lý AI hỏi đáp thời tiết, cảnh báo, mô phỏng what-if và giải thích kết quả (Module 4).
 */
@SpringBootApplication(scanBasePackages = {"com.weather.chatbot", "com.weather.commons"})
@ConfigurationPropertiesScan
@EnableDiscoveryClient
public class ChatbotApplication {
    public static void main(String[] args) {
        SpringApplication.run(ChatbotApplication.class, args);
    }
}
