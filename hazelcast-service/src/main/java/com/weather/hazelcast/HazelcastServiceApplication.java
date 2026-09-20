package com.weather.hazelcast;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

@SpringBootApplication
@EnableDiscoveryClient
public class HazelcastServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(HazelcastServiceApplication.class, args);
    }
}
