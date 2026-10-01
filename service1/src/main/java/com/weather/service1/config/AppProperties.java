package com.weather.service1.config;

import com.weather.service1.constant.ApiPaths;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * Cấu hình "app.*" của service1 (bản đồ, geocode, thời tiết, cache). Giá trị mặc định dùng được khi không có config server.
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Cache cache = new Cache();
    private MapProps map = new MapProps();
    private Geo geo = new Geo();
    private Weather weather = new Weather();

    @Data
    public static class Cache {
        /** false: chỉ dùng cache bộ nhớ, không gọi Hazelcast. */
        private boolean hazelcastEnabled = true;
        /** Sau khi Hazelcast lỗi, bỏ qua cụm trong khoảng này. */
        private Duration retryAfter = Duration.ofSeconds(30);
        private int localMaxEntries = 20_000;
        /** TTL của bản sao trong bộ nhớ khi ghi với TTL mặc định của map trên cụm (ttl null). */
        private Duration localDefaultTtl = Duration.ofHours(1);
        /** Cụm Hazelcast mà client kết nối (ghi đè cluster-name / cluster-members của hazelcast-client.yaml). */
        private Cluster cluster = new Cluster();
    }

    /**
     * Địa chỉ cụm "weather-twin" cho Hazelcast client (config/HazelcastClientConfig). config-service map sang cùng
     * biến môi trường HZ_CLUSTER_NAME / HZ_MEMBERS / HZ_PORT với hazelcast-service.
     */
    @Data
    public static class Cluster {
        private String name = "weather-twin";
        /** Host member ("10.0.0.5") hoặc host:cổng ("10.0.0.5:5701"); host không kèm cổng được thử các cổng port..port+portCount-1. */
        private List<String> members = List.of("127.0.0.1");
        /** Cổng đầu tiên của member (bằng weather.hazelcast.port của hazelcast-service). */
        private int port = 5701;
        /** Số cổng thử cho mỗi host (bằng weather.hazelcast.port-count của hazelcast-service). */
        private int portCount = 3;
    }

    @Data
    public static class MapProps {
        private int communeMinZoom = 9;
        /** Cache-Control max-age của GeoJSON ranh giới (/api/v1/map/boundaries/**). */
        private Duration boundaryMaxAge = Duration.ofDays(1);
        /** Thời gian giữ cấu hình lớp (weather_layer_configs) trong bộ nhớ trước khi đọc lại MongoDB. */
        private Duration layerConfigTtl = Duration.ofMinutes(5);
        private View view = new View();
        private Sovereignty sovereignty = new Sovereignty();
        private Basemap basemap = new Basemap();
        private Radar radar = new Radar();
    }

    /** Khung nhìn ban đầu của bản đồ (trả trong /api/v1/map/config). */
    @Data
    public static class View {
        /** [lat, lon]. */
        private List<Double> center = List.of(16.2, 106.3);
        private double zoom = 5.5;
        private int minZoom = 4;
        private int maxZoom = 18;
        /** [[lat, lon] góc tây nam, [lat, lon] góc đông bắc]. */
        private List<List<Double>> maxBounds = List.of(List.of(3.0, 98.0), List.of(25.0, 122.0));
    }

    /** Nhãn chủ quyền trên bản đồ (Hoàng Sa, Trường Sa, Biển Đông). */
    @Data
    public static class Sovereignty {
        /** minZoom của mọi nhãn chủ quyền. */
        private int labelMinZoom = 4;
        /** Vị trí nhãn Biển Đông (nhãn quần đảo lấy theo labelPoint trong geo/special-zones.geojson). */
        private double eastSeaLabelLat = 13.4;
        private double eastSeaLabelLon = 113.6;
    }

    @Data
    public static class Basemap {
        private String provider = "openfreemap";
        private String lightStyleUrl = "https://tiles.openfreemap.org/styles/positron";
        private String darkStyleUrl = "https://tiles.openfreemap.org/styles/dark";
        private int nativeMaxZoom = 14;
        private Duration styleCacheTtl = Duration.ofHours(24);
        private Duration fetchTimeout = Duration.ofSeconds(10);
        /** Timeout kết nối tối đa khi tải style (không vượt fetchTimeout). */
        private Duration connectTimeout = Duration.ofSeconds(3);
        /** Cache-Control max-age của /api/v1/map/style.json. */
        private Duration styleMaxAge = Duration.ofHours(1);
        /** Upstream lỗi: chờ khoảng này mới tải lại style (trong lúc chờ trả bản tốt gần nhất / bản dự phòng). */
        private Duration retryAfterFailure = Duration.ofMinutes(5);
        /**
         * URL style đã vá trả cho frontend trong /api/v1/map/config (bản tối thêm ?theme=dark).
         * Mặc định là đường dẫn của MapController ({@link ApiPaths#MAP} + {@link ApiPaths#MAP_STYLE}).
         */
        private String styleUrl = ApiPaths.MAP + ApiPaths.MAP_STYLE;
        /** HTML ghi công, hoặc khóa message i18n (mặc định map.attribution.basemap) để dịch theo ngôn ngữ của request. */
        private String attribution = "map.attribution.basemap";
    }

    @Data
    public static class Radar {
        private boolean enabled = true;
        private String metadataUrl = "https://api.rainviewer.com/public/weather-maps.json";
        private int colorScheme = 2;
        private int maxNativeZoom = 7;
        private double opacity = 0.6;
        private String attribution = "<a href=\"https://www.rainviewer.com/api.html\" target=\"_blank\" rel=\"noopener\">RainViewer</a>";
    }

    @Data
    public static class Geo {
        private String userAgent = "WeatherTwinAI/1.0 (student capstone; https://github.com/DATN-D22-PTIT/Back_End)";
        /** minLon,minLat,maxLon,maxLat. */
        private String searchBbox = "102.1,6.8,117.9,23.4";
        private Duration searchCacheTtl = Duration.ofDays(7);
        private Duration suggestCacheTtl = Duration.ofHours(1);
        private Duration reverseCacheTtl = Duration.ofHours(24);
        /** TTL cache của gợi ý / tìm kiếm khi nguồn ngoài không trả lời (kết quả chưa đầy đủ). */
        private Duration degradedCacheTtl = Duration.ofMinutes(2);
        /** TTL cache của reverse chưa đầy đủ (Nominatim lỗi) hoặc "ngoài Việt Nam". */
        private Duration reverseShortCacheTtl = Duration.ofMinutes(10);
        /** Số ký tự tối thiểu (sau khi bỏ dấu, bỏ ký tự đặc biệt) để tìm kiếm; ngắn hơn -> danh sách rỗng. */
        private int minQueryLength = 2;
        /** Chuỗi tìm kiếm dài hơn bị cắt còn chừng này ký tự. */
        private int maxQueryLength = 200;
        /** Số kết quả mặc định của /geo/search/suggest khi không truyền limit. */
        private int suggestDefaultLimit = 8;
        /** Số kết quả mặc định của /geo/search khi không truyền limit. */
        private int searchDefaultLimit = 10;
        /** limit tối đa của /geo/search/suggest và /geo/search (limit nhỏ hơn 1 -> 1). */
        private int maxLimit = 20;
        /** Hai kết quả cùng tên cách nhau dưới khoảng này (km) coi là trùng. */
        private double duplicateDistanceKm = 1.5;
        /** Điểm trên biển ven bờ / vịnh: gán cho xã gần nhất trong bán kính này (mét, ~12 hải lý lãnh hải). */
        private double coastalMaxMeters = 22_000;
        /** Độ dài tối đa của X-Session-Id (khách); dài hơn -> 400 geo.sessionId.invalid. */
        private int sessionIdMaxLength = 100;
        private Upstream photon = new Upstream("https://photon.komoot.io", 2, Duration.ofSeconds(4));
        private Upstream nominatim = new Upstream("https://nominatim.openstreetmap.org", 1, Duration.ofSeconds(8));
        /** Chu kỳ làm mới lượt của rate limiter (requestsPerSecond lượt mỗi chu kỳ). */
        private Duration rateLimitRefreshPeriod = Duration.ofSeconds(1);
        private CircuitBreakerProps circuitBreaker = new CircuitBreakerProps();

        public Geo() {
            // /geo/search (Enter) và reverse chờ tối đa 2 s để lấy lượt Nominatim thay vì bỏ qua ngay.
            nominatim.setMaxWait(Duration.ofSeconds(2));
        }
    }

    /** Circuit breaker cho Photon / Nominatim (đếm theo số lần gọi). */
    @Data
    public static class CircuitBreakerProps {
        private int slidingWindowSize = 10;
        private int minimumNumberOfCalls = 5;
        /** % lỗi để mở mạch. */
        private float failureRateThreshold = 50;
        private Duration slowCallDurationThreshold = Duration.ofSeconds(4);
        /** % gọi chậm để mở mạch. */
        private float slowCallRateThreshold = 80;
        private Duration waitDurationInOpenState = Duration.ofSeconds(60);
        private int permittedNumberOfCallsInHalfOpenState = 2;
    }

    @Data
    public static class Upstream {
        private boolean enabled = true;
        private String baseUrl;
        private int requestsPerSecond;
        /** Timeout đọc (và tổng) của một request. */
        private Duration timeout;
        /** Timeout kết nối (ngắn: nguồn không tới được thì lui về kết quả nội bộ nhanh). */
        private Duration connectTimeout = Duration.ofMillis(3000);
        /** Thời gian tối đa chờ lượt rate limit; 0 = hết lượt thì bỏ qua ngay. */
        private Duration maxWait = Duration.ZERO;

        public Upstream() {
        }

        public Upstream(String baseUrl, int requestsPerSecond, Duration timeout) {
            this.baseUrl = baseUrl;
            this.requestsPerSecond = requestsPerSecond;
            this.timeout = timeout;
        }
    }

    @Data
    public static class Weather {
        private String openMeteoUrl = "https://api.open-meteo.com/v1/forecast";
        private String timezone = "Asia/Ho_Chi_Minh";
        private boolean schedulerEnabled = true;
        private boolean startupFetch = true;
        private String provinceCron = "0 */15 * * * *";
        private String gridCron = "0 5 * * * *";
        private double gridSpacing = 0.45;
        private double gridMinLat = 8.0;
        private double gridMaxLat = 23.5;
        private double gridMinLon = 102.0;
        private double gridMaxLon = 110.0;
        /**
         * Độ dài một lượt job tỉnh / lưới: khóa job_locks theo lượt và cửa sổ "dữ liệu còn mới" khi khởi động.
         * Phải bằng chu kỳ của province-cron / grid-cron: chu kỳ cron ngắn hơn lượt thì hai lần chạy rơi vào cùng một lượt
         * và lần sau bị bỏ qua.
         */
        private Duration provinceSlot = Duration.ofMinutes(15);
        private Duration gridSlot = Duration.ofMinutes(60);
        private int maxLocationsPerRequest = 100;
        private Duration timeout = Duration.ofSeconds(10);
        private int retries = 2;
        /** Chờ trước lần thử lại thứ n = n × retryBackoff. */
        private Duration retryBackoff = Duration.ofSeconds(1);
        private Duration staleAfter = Duration.ofMinutes(45);
        /** TTL ảnh chụp lưới "snapshot:grid" trên Hazelcast weather-current. */
        private Duration gridCacheTtl = Duration.ofMinutes(10);
        /** Chỉ đọc bản ghi weather_grid_data trong khoảng này khi dựng ảnh chụp lưới. */
        private Duration gridLookback = Duration.ofHours(6);
        private ExecutorProps executor = new ExecutorProps();
    }

    /** Executor "weatherTaskExecutor" chạy lượt nạp thời tiết khi khởi động (không chặn startup). */
    @Data
    public static class ExecutorProps {
        private int coreSize = 1;
        private int maxSize = 2;
        private int queueCapacity = 10;
    }
}
