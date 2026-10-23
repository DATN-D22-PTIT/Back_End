package com.weather.hazelcast;

import com.hazelcast.client.config.ClientClasspathYamlConfig;
import com.hazelcast.client.config.ClientConfig;
import com.hazelcast.client.config.ClientConnectionStrategyConfig;
import com.hazelcast.config.EvictionPolicy;
import com.hazelcast.config.MapConfig;
import com.hazelcast.config.MaxSizePolicy;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.weather.security.config.JwtProperties;
import com.weather.security.jwt.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Khởi động member thật trên port trống, cluster name ngẫu nhiên để không đụng cụm dev đang chạy. Quyền ADMIN lấy từ access
 * token (Authorization: Bearer), header X-User-Roles của client bị bỏ qua.
 */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "spring.config.import=",
        "eureka.client.enabled=false",
        "management.endpoint.health.show-details=always"
})
@AutoConfigureMockMvc
class HazelcastServiceApplicationTests {

    private static final String CLUSTER = "wf-test-" + UUID.randomUUID().toString().substring(0, 8);

    @DynamicPropertySource
    static void hazelcastProps(DynamicPropertyRegistry registry) {
        int port = freePort();
        registry.add("weather.hazelcast.cluster-name", () -> CLUSTER);
        registry.add("weather.hazelcast.instance-name", () -> CLUSTER + "-member");
        registry.add("weather.hazelcast.port", () -> port);
        registry.add("weather.hazelcast.port-auto-increment", () -> false);
        registry.add("weather.hazelcast.members", () -> "127.0.0.1:" + port);
    }

    @Autowired
    private HazelcastInstance hazelcast;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwt;

    @Value("${jwt.secret}")
    private String secret;

    @Test
    void memberUsesContractMapConfigs() {
        assertThat(hazelcast.getConfig().getClusterName()).isEqualTo(CLUSTER);
        assertThat(hazelcast.getConfig().getNetworkConfig().getJoin().getMulticastConfig().isEnabled()).isFalse();
        assertThat(hazelcast.getConfig().getJetConfig().isEnabled()).isFalse();

        assertTtl("weather-current", 900);
        assertTtl("forecast-hourly", 1800);
        assertTtl("rate-limit", 60);

        MapConfig search = mapConfig("map-search");
        assertThat(search.getTimeToLiveSeconds()).isEqualTo(3600);
        assertThat(search.getEvictionConfig().getEvictionPolicy()).isEqualTo(EvictionPolicy.LFU);
        assertThat(search.getEvictionConfig().getMaxSizePolicy()).isEqualTo(MaxSizePolicy.PER_NODE);
        assertThat(search.getEvictionConfig().getSize()).isEqualTo(10000);

        MapConfig geocode = mapConfig("geocode-reverse");
        assertThat(geocode.getTimeToLiveSeconds()).isEqualTo(86400);
        assertThat(geocode.getEvictionConfig().getEvictionPolicy()).isEqualTo(EvictionPolicy.LFU);
        assertThat(geocode.getEvictionConfig().getSize()).isEqualTo(20000);

        MapConfig boundaries = mapConfig("boundaries");
        assertThat(boundaries.getTimeToLiveSeconds()).isZero();
        assertThat(boundaries.getMaxIdleSeconds()).isEqualTo(86400);
    }

    @Test
    void clientExampleYamlIsValid() {
        ClientConfig client = new ClientClasspathYamlConfig("hazelcast-client-example.yaml");
        assertThat(client.getClusterName()).isEqualTo("weather-twin");
        assertThat(client.getNetworkConfig().getAddresses()).contains("127.0.0.1:5701");
        ClientConnectionStrategyConfig strategy = client.getConnectionStrategyConfig();
        assertThat(strategy.isAsyncStart()).isTrue();
        assertThat(strategy.getReconnectMode()).isEqualTo(ClientConnectionStrategyConfig.ReconnectMode.ASYNC);
        assertThat(strategy.getConnectionRetryConfig().getClusterConnectTimeoutMillis()).isEqualTo(-1);
    }

    @Test
    void healthIsPublic() throws Exception {
        mockMvc.perform(get("/api/v1/cache/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.clusterName").value(CLUSTER))
                .andExpect(jsonPath("$.data.clusterState").value("ACTIVE"))
                .andExpect(jsonPath("$.data.memberCount").value(1));
    }

    @Test
    void actuatorHealthIncludesHazelcast() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.hazelcast.status").value("UP"));
    }

    @Test
    void mapsRequireAdmin() throws Exception {
        mockMvc.perform(get("/api/v1/cache/maps"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("error.unauthorized"));
        // Header định danh do client tự gửi không còn được tin.
        mockMvc.perform(get("/api/v1/cache/maps").header("X-User-Roles", "ADMIN"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/cache/maps").header("Authorization", bearer("USER", "RESEARCHER")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.forbidden"));
        mockMvc.perform(get("/api/v1/cache/maps").header("Authorization", "Bearer khong-phai-jwt"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/cache/maps/weather-current"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/cache/maps/weather-current/01").header("Authorization", bearer("USER")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokenIsForbiddenWithRefreshCode() throws Exception {
        mockMvc.perform(get("/api/v1/cache/maps").header("Authorization", expiredBearer("ADMIN")).header("Accept-Language", "en"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("auth.token.expired"))
                .andExpect(jsonPath("$.message").value("Your session has expired, please refresh the token"));
        // /health public: token hết hạn bị bỏ qua.
        mockMvc.perform(get("/api/v1/cache/health").header("Authorization", expiredBearer("USER")))
                .andExpect(status().isOk());
    }

    @Test
    void adminCanListMaps() throws Exception {
        mockMvc.perform(get("/api/v1/cache/maps").header("Authorization", bearer("USER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].name").value(hasItems(
                        "weather-current", "forecast-hourly", "map-search",
                        "geocode-reverse", "boundaries", "rate-limit")))
                .andExpect(jsonPath("$.data[?(@.name == 'map-search')].ttlSeconds").value(hasItem(3600)))
                .andExpect(jsonPath("$.data[?(@.name == 'map-search')].evictionPolicy").value(hasItem("LFU")));
    }

    @Test
    void adminCanEvictKeyAndClearMap() throws Exception {
        IMap<String, String> map = hazelcast.getMap("weather-current");
        map.put("01", "{\"temp\":30}");
        map.put("79", "{\"temp\":33}");
        map.put("48", "{\"temp\":31}");

        mockMvc.perform(delete("/api/v1/cache/maps/weather-current/01").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.removedEntries").value(1));
        assertThat(map.containsKey("01")).isFalse();

        mockMvc.perform(delete("/api/v1/cache/maps/weather-current/01").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/v1/cache/maps/weather-current").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("cache.map.cleared"))
                .andExpect(jsonPath("$.message").value("Đã xóa dữ liệu map weather-current"))
                .andExpect(jsonPath("$.data.removedEntries").value(2));
        assertThat(map.size()).isZero();

        mockMvc.perform(delete("/api/v1/cache/maps/khong-ton-tai").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void webErrorsKeepTheirStatus() throws Exception {
        mockMvc.perform(get("/api/v1/cache/khong-co"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(delete("/api/v1/cache/health"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("error.methodNotAllowed"));
    }

    @Test
    void messagesFollowAcceptLanguage() throws Exception {
        mockMvc.perform(get("/api/v1/cache/maps"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.unauthorized"))
                .andExpect(jsonPath("$.message").value("Bạn chưa đăng nhập hoặc phiên đăng nhập đã hết hạn"));
        mockMvc.perform(get("/api/v1/cache/maps").header("Authorization", bearer("USER")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.forbidden"))
                .andExpect(jsonPath("$.message").value("Bạn không có quyền thực hiện thao tác này"));
        mockMvc.perform(get("/api/v1/cache/maps").header("Authorization", bearer("USER")).header("Accept-Language", "en"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.forbidden"))
                .andExpect(jsonPath("$.message").value("You do not have permission to perform this action"));
        mockMvc.perform(delete("/api/v1/cache/maps/khong-ton-tai").header("Authorization", bearer("ADMIN"))
                        .header("Accept-Language", "en-US,en;q=0.9"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("cache.map.notFound"))
                .andExpect(jsonPath("$.message").value("Map khong-ton-tai not found"));
        mockMvc.perform(get("/api/v1/cache/khong-co").header("Accept-Language", "en"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("error.notFound"))
                .andExpect(jsonPath("$.message").value("Resource not found"));
        mockMvc.perform(get("/api/v1/cache/khong-co"))
                .andExpect(jsonPath("$.code").value("error.notFound"))
                .andExpect(jsonPath("$.message").value("Không tìm thấy tài nguyên"));
    }

    private String bearer(String... roles) {
        return "Bearer " + jwt.generateAccessToken("65f000000000000000000099", "admin@example.com", "Admin", List.of(roles));
    }

    /** Token đúng chữ ký nhưng đã hết hạn 60 giây trước. */
    private String expiredBearer(String... roles) {
        JwtProperties props = new JwtProperties();
        props.setSecret(secret);
        props.setAccessTokenExpiration(-60);
        return "Bearer " + new JwtTokenProvider(props).generateAccessToken("65f000000000000000000099", "admin@example.com",
                "Admin", List.of(roles));
    }

    private void assertTtl(String name, int ttl) {
        assertThat(mapConfig(name).getTimeToLiveSeconds()).as(name).isEqualTo(ttl);
    }

    private MapConfig mapConfig(String name) {
        assertThat(hazelcast.getConfig().getMapConfigs()).containsKey(name);
        return hazelcast.getConfig().findMapConfig(name);
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
