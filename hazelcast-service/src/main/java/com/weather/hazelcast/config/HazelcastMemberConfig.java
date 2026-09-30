package com.weather.hazelcast.config;

import com.hazelcast.config.ClasspathYamlConfig;
import com.hazelcast.config.Config;
import com.hazelcast.config.JoinConfig;
import com.hazelcast.config.NetworkConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * Nạp hazelcast.yaml (map, properties) rồi ghi đè phần phụ thuộc môi trường.
 * Spring Boot thấy bean {@link Config} sẽ tự tạo HazelcastInstance và shutdown khi đóng context.
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class HazelcastMemberConfig {

    public static final String BASE_CONFIG = "hazelcast.yaml";

    @Bean
    public Config hazelcastConfig(HazelcastMemberProperties props) {
        Config config = new ClasspathYamlConfig(BASE_CONFIG);
        config.setClusterName(props.getClusterName());
        config.setInstanceName(props.getInstanceName());

        NetworkConfig network = config.getNetworkConfig();
        network.setPort(props.getPort());
        network.setPortAutoIncrement(props.isPortAutoIncrement());
        network.setPortCount(props.getPortCount());
        if (StringUtils.hasText(props.getPublicAddress())) {
            network.setPublicAddress(props.getPublicAddress().trim());
        }

        List<String> members = props.getMembers().stream()
                .map(String::trim)
                .filter(StringUtils::hasText)
                .toList();
        JoinConfig join = network.getJoin();
        join.getAutoDetectionConfig().setEnabled(false);
        join.getMulticastConfig().setEnabled(false);
        join.getTcpIpConfig().setEnabled(true).setMembers(members);

        log.info("Hazelcast member: cluster={}, instance={}, port={}{}, members={}",
                props.getClusterName(), props.getInstanceName(), props.getPort(),
                props.isPortAutoIncrement() ? "+" + (props.getPortCount() - 1) : "", members);
        return config;
    }
}
