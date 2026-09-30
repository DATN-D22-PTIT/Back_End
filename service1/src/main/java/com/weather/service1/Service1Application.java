package com.weather.service1;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * service1: dịch vụ bản đồ / địa lý (ranh giới hành chính, basemap, tìm kiếm, reverse geocode, lớp thời tiết).
 */
@SpringBootApplication(scanBasePackages = {"com.weather.service1", "com.weather.commons"})
@ConfigurationPropertiesScan
@EnableDiscoveryClient
@EnableScheduling
public class Service1Application {
    public static void main(String[] args) {
        SpringApplication.run(Service1Application.class, args);
    }
}
