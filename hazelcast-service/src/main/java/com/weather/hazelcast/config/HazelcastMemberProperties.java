package com.weather.hazelcast.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Tham số mạng của member, lấy từ "weather.hazelcast.*" (config-service map sang env HZ_*).
 * Giá trị mặc định đủ để chạy local khi không có config-service.
 */
@Data
@ConfigurationProperties(prefix = "weather.hazelcast")
public class HazelcastMemberProperties {

    private String clusterName = "weather-twin";

    private String instanceName = "weather-twin-member";

    private int port = 5701;

    private boolean portAutoIncrement = true;

    /** Số port thử khi auto-increment: 5701..5703. */
    private int portCount = 3;

    /** Danh sách member cho TCP-IP join, ví dụ "10.0.0.5,10.0.0.6:5701". */
    private List<String> members = new ArrayList<>(List.of("127.0.0.1"));

    /** Địa chỉ quảng bá cho client/member khác (để trống = Hazelcast tự chọn). */
    private String publicAddress;
}
