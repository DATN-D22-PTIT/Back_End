package com.weather.service1.config;

import com.hazelcast.client.config.ClientClasspathYamlConfig;
import com.hazelcast.client.config.ClientConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Nạp hazelcast-client.yaml (properties, chiến lược kết nối lại) rồi ghi đè tên cụm và địa chỉ member từ
 * "app.cache.cluster.*" (đọc env HZ_CLUSTER_NAME / HZ_MEMBERS / HZ_PORT như hazelcast-service),
 * vì YAML của Hazelcast chỉ thay ${} bằng system property, không đọc được biến môi trường.
 * Spring Boot thấy bean {@link ClientConfig} sẽ tự tạo client HazelcastInstance và shutdown khi đóng context.
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class HazelcastClientConfig {

    public static final String BASE_CONFIG = "hazelcast-client.yaml";

    @Bean
    public ClientConfig clientConfig(AppProperties props, ResourceLoader resourceLoader) {
        AppProperties.Cluster cluster = props.getCache().getCluster();
        ClientConfig config = new ClientClasspathYamlConfig(BASE_CONFIG);
        // Như cấu hình từ file của Spring Boot: dùng class loader của ứng dụng.
        config.setClassLoader(resourceLoader.getClassLoader());
        config.setClusterName(cluster.getName());
        List<String> addresses = addresses(cluster);
        config.getNetworkConfig().setAddresses(addresses);
        log.info("Hazelcast client: cluster={}, members={}", cluster.getName(), addresses);
        return config;
    }

    /** Host không kèm cổng -> host:port .. host:(port + portCount - 1); mục đã có cổng giữ nguyên. */
    private static List<String> addresses(AppProperties.Cluster cluster) {
        List<String> result = new ArrayList<>();
        for (String member : cluster.getMembers()) {
            String address = member.trim();
            if (!StringUtils.hasText(address)) {
                continue;
            }
            if (address.contains(":")) {
                result.add(address);
                continue;
            }
            for (int i = 0; i < Math.max(1, cluster.getPortCount()); i++) {
                result.add(address + ":" + (cluster.getPort() + i));
            }
        }
        return result;
    }
}
