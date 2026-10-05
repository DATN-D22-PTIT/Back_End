package com.weather.service2;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * service2: dự báo thời tiết theo vị trí cụ thể (Module 2) - xác định vị trí (UC2.1), tìm kiếm/lịch sử (UC2.2),
 * dự báo giờ (UC2.3), dự báo ngày (UC2.4), đối chiếu ngày trước (UC2.5).
 */
@SpringBootApplication(scanBasePackages = {"com.weather.service2", "com.weather.commons"})
@ConfigurationPropertiesScan
@EnableDiscoveryClient
@EnableScheduling
public class Service2Application {
    public static void main(String[] args) {
        SpringApplication.run(Service2Application.class, args);
    }
}
