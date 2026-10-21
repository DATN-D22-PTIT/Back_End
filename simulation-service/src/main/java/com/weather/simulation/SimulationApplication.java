package com.weather.simulation;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * simulation-service: mô phỏng kịch bản thời tiết (Module 3: kịch bản, vùng khí hậu, phiên chạy qua ai-engine, kết quả,
 * đánh giá với quan trắc) và quản lý dữ liệu & mô hình AI (Module 5: dữ liệu thu thập, tra cứu quan trắc, xuất Excel, nguồn
 * dữ liệu, phiên bản model AI).
 */
@SpringBootApplication(scanBasePackages = {"com.weather.simulation", "com.weather.commons"})
@ConfigurationPropertiesScan
@EnableDiscoveryClient
@EnableScheduling
@EnableAsync
public class SimulationApplication {
    public static void main(String[] args) {
        SpringApplication.run(SimulationApplication.class, args);
    }
}
