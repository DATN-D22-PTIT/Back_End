package com.weather.hazelcast;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * Service chạy embedded Hazelcast MEMBER của cụm "weather-twin" và cung cấp API quản trị cache.
 * Quét thêm com.weather.commons để dùng GlobalExceptionHandler chung.
 */
@SpringBootApplication(scanBasePackages = {"com.weather.hazelcast", "com.weather.commons"})
@ConfigurationPropertiesScan
@EnableDiscoveryClient
public class HazelcastServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(HazelcastServiceApplication.class, args);
    }
}
