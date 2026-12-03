package com.weather.service1.config;

import com.weather.service1.constant.ApiPaths;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.NotificationScope;
import com.weather.service1.model.NotificationType;
import com.weather.service1.model.ThunderRisk;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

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
    private AdvisoryProps advisory = new AdvisoryProps();
    private AirQualityProps airQuality = new AirQualityProps();
    private MarineProps marine = new MarineProps();
    private StormProps storm = new StormProps();
    private FloodProps flood = new FloodProps();
    private NewsProps news = new NewsProps();
    private NotificationProps notification = new NotificationProps();
    private JobsProps jobs = new JobsProps();
    private RetentionProps retention = new RetentionProps();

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
        /**
         * Id feature OpenMapTiles (nút OSM: id nút × 10 + 1) của nhãn địa danh trùng lặp bị ẩn khỏi lớp "place" của basemap.
         * Mặc định 3694884311 = nút OSM 369488431: nhãn "Đặc khu Cát Hải" thứ hai (trên đảo Cát Hải) vì quan hệ ranh giới OSM
         * 3769311 có hai nút vai trò "label" cùng tên, cùng wikidata Q5051032; giữ nút 13041290416 tại trung tâm đặc khu
         * (Cát Bà, trùng tâm xã 11914 của hệ thống).
         */
        private List<Long> suppressedPlaceIds = List.of(3_694_884_311L);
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
        /** Số địa điểm yêu thích tối đa của một người dùng (PUT /api/v1/geo/favorites); nhiều hơn -> 400 geo.favorites.tooMany. */
        private int maxFavorites = 10;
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
        /**
         * Job dự báo lưới + điểm tỉnh (weather_grid_forecast, mỗi 3 giờ lúc phút thứ 5): Open-Meteo /v1/forecast 16 biến
         * ({@code OpenMeteoClient.GRID_VARIABLES}), grid-forecast-past-hours giờ trước + grid-forecast-hours giờ tới; mỗi lượt
         * ghi luôn giá trị giờ hiện tại vào weather_grid_data. Thay job lưới "hiện tại" mỗi giờ trước đây (tiết kiệm hạn mức).
         */
        private String gridForecastCron = "0 5 */3 * * *";
        private double gridSpacing = 0.45;
        private double gridMinLat = 8.0;
        private double gridMaxLat = 23.5;
        private double gridMinLon = 102.0;
        private double gridMaxLon = 110.0;
        /**
         * Độ dài một lượt job tỉnh / dự báo lưới: khóa job_locks theo lượt và cửa sổ "dữ liệu còn mới" khi khởi động.
         * Phải bằng chu kỳ của province-cron / grid-forecast-cron: chu kỳ cron ngắn hơn lượt thì hai lần chạy rơi vào cùng
         * một lượt và lần sau bị bỏ qua.
         */
        private Duration provinceSlot = Duration.ofMinutes(15);
        private Duration gridForecastSlot = Duration.ofHours(3);
        /**
         * Số giờ dự báo tới (tính cả giờ hiện tại) job lưới lấy về. Dài hơn timeline-hours ít nhất một chu kỳ job (3 giờ) để
         * giữa hai lượt thanh thời gian vẫn đủ timeline-hours giờ; không tốn thêm hạn mức (dưới 14 ngày tính như nhau).
         */
        private int gridForecastHours = 48;
        /** Số giờ của thanh thời gian bản đồ (tính cả giờ hiện tại): khung của /times và tham số time (/map/weather, /grid). */
        private int timelineHours = 24;
        /** Số giờ trước giờ hiện tại lấy thêm (thanh thời gian vẫn có giờ vừa qua khi đổi giờ giữa hai lượt). */
        private int gridForecastPastHours = 1;
        /**
         * Tham số time được lùi tới chừng này trước giờ hiện tại (client vừa lấy /times trước khi sang giờ mới); xa hơn hoặc quá
         * timeline-hours giờ tới -> 400 weather.time.outOfRange.
         */
        private Duration timePastGrace = Duration.ofHours(1);
        /** Dự báo lưới có issuedAt cũ hơn khoảng này (1,5 lượt) thì giá trị lớp theo dự báo coi là stale. */
        private Duration forecastStaleAfter = Duration.ofMinutes(270);
        /** Số tọa độ tối đa của một request Open-Meteo nhiều điểm (forecast, marine, flood). */
        private int maxLocationsPerRequest = 100;
        private Duration timeout = Duration.ofSeconds(10);
        private int retries = 2;
        /** Chờ trước lần thử lại thứ n = n × retryBackoff. */
        private Duration retryBackoff = Duration.ofSeconds(1);
        /** Dữ liệu tỉnh (region_weather_current, cập nhật mỗi province-slot) cũ hơn khoảng này thì coi là stale. */
        private Duration staleAfter = Duration.ofMinutes(45);
        /**
         * Ngưỡng stale của dữ liệu lưới hiện tại (lớp cấp xã, /map/weather/grid không có time): giá trị giờ hiện tại lấy từ
         * weather_grid_forecast (observedAt = đầu giờ), thiếu thì bản mới nhất của weather_grid_data; mặc định 1,5 giờ.
         */
        private Duration gridStaleAfter = Duration.ofMinutes(90);
        /**
         * TTL ảnh chụp lưới "snapshot:grid" và ảnh chụp dự báo "snapshot:forecast:&lt;giờ&gt;" trên Hazelcast weather-current
         * (ảnh chụp giờ hiện tại hết hạn sớm hơn khi sang giờ mới).
         */
        private Duration gridCacheTtl = Duration.ofMinutes(10);
        /** Chỉ đọc bản ghi weather_grid_data trong khoảng này khi dựng ảnh chụp lưới. */
        private Duration gridLookback = Duration.ofHours(6);
        private ExecutorProps executor = new ExecutorProps();
    }

    /**
     * Cảnh báo / gợi ý 48 giờ tới (app.advisory.*): job làm mới cảnh báo từ dự báo theo giờ của service2 và ngưỡng của từng luật.
     * Ngưỡng nắng nóng / rét đậm / rét hại / mưa lớn theo Quyết định 18/2021/QĐ-TTg (dự báo, cảnh báo thiên tai); gió theo
     * thang Beaufort (cấp 6 = 39–49 km/h, cấp 7 = 50–61, cấp 8 = 62–74); nồm ẩm, sương mù là ngưỡng kinh nghiệm.
     */
    @Data
    public static class AdvisoryProps {
        /** Job làm mới cảnh báo 34 tỉnh từ service2 (mặc định mỗi giờ, phút thứ 10). */
        private String forecastCron = "0 10 * * * *";
        /**
         * Độ dài một lượt job dự báo: khóa job_locks, issuedAt (= mốc bắt đầu lượt) và cửa sổ "dữ liệu còn mới" khi khởi
         * động. Phải bằng chu kỳ của forecast-cron.
         */
        private Duration forecastSlot = Duration.ofMinutes(60);
        /** Khung "N giờ tới" của cảnh báo; service1 lấy N + 1 mốc từ service2 (tối đa 72 của service2). */
        private int horizonHours = 48;
        /** Nguồn dự báo theo giờ: service2 qua Eureka. */
        private ForecastService forecastService = new ForecastService();
        /** TTL cache danh sách cảnh báo 34 tỉnh (Hazelcast advisories, khóa snapshot:all); job nạp xong ghi lại ngay. */
        private Duration cacheTtl = Duration.ofMinutes(5);
        private Heat heat = new Heat();
        private Cold cold = new Cold();
        private HeavyRain heavyRain = new HeavyRain();
        private StrongWind strongWind = new StrongWind();
        private Humid humid = new Humid();
        private Fog fog = new Fog();
        private Thunderstorm thunderstorm = new Thunderstorm();
        private Frost frost = new Frost();
        private RoughSea roughSea = new RoughSea();
        private Commute commute = new Commute();
    }

    /**
     * Gọi service2 GET /api/v1/forecast/hourly (client/ForecastServiceClient). baseUrl: host là service id trên Eureka
     * (RestClient @LoadBalanced); chạy không có Eureka thì khai spring.cloud.discovery.client.simple.instances.service2[0].uri.
     */
    @Data
    public static class ForecastService {
        private String baseUrl = "http://service2";
        private Duration connectTimeout = Duration.ofSeconds(2);
        /** Timeout đọc một request (service2 có thể gọi Open-Meteo trong request). */
        private Duration timeout = Duration.ofSeconds(15);
        private int retries = 1;
        /** Chờ trước lần thử lại thứ n = n × retryBackoff. */
        private Duration retryBackoff = Duration.ofSeconds(2);
        /** Nghỉ giữa hai tỉnh (gọi tuần tự, 34 request mỗi lượt; dưới rate limit 20 req/s theo IP của service2). */
        private Duration requestDelay = Duration.ofMillis(300);
        /** TTL chuỗi dự báo của mỗi tỉnh trên Hazelcast advisories: service2 lỗi thì giữ bản trước tối đa chừng này. */
        private Duration seriesTtl = Duration.ofHours(6);
    }

    /** Nắng nóng theo nhiệt độ cao nhất ngày (°C), QĐ 18/2021/QĐ-TTg. */
    @Data
    public static class Heat {
        /** HEAT (WARNING): nắng nóng. */
        private double warning = 35.0;
        /** HEAT_SEVERE (WARNING): nắng nóng gay gắt. */
        private double severe = 37.0;
        /** HEAT_EXTREME (DANGER): nắng nóng đặc biệt gay gắt. */
        private double extreme = 39.0;
    }

    /** Rét theo nhiệt độ trung bình ngày (°C), QĐ 18/2021/QĐ-TTg. */
    @Data
    public static class Cold {
        /** COLD (WARNING): rét đậm. */
        private double warning = 15.0;
        /** COLD_SEVERE (DANGER): rét hại. */
        private double severe = 13.0;
        /** Số giờ có nhiệt độ tối thiểu của một ngày để tính trung bình ngày (ngày thiếu giờ, vd. cuối khung dự báo, bị bỏ qua). */
        private int minHours = 24;
    }

    /** Mưa lớn theo tổng lượng mưa trong cửa sổ trượt (mm). */
    @Data
    public static class HeavyRain {
        /** HEAVY_RAIN (WARNING): mưa lớn. */
        private double warning = 50.0;
        /** HEAVY_RAIN (DANGER): mưa rất lớn. */
        private double danger = 100.0;
        /** Độ dài cửa sổ trượt (giờ). */
        private int windowHours = 24;
        /** Giờ có lượng mưa từ mức này (mm) là giờ có mưa: from / to của cảnh báo bỏ các giờ khô ở hai đầu. */
        private double wetHourMin = 0.1;
    }

    /** Gió mạnh (km/h). */
    @Data
    public static class StrongWind {
        /** Tốc độ gió từ cấp 6 -> WARNING. */
        private double speed = 39.0;
        /** Hoặc gió giật từ cấp 7 -> WARNING. */
        private double gust = 50.0;
        /** Tốc độ gió từ cấp 8 -> DANGER. */
        private double dangerSpeed = 62.0;
        /** Số giờ liên tiếp tối thiểu. */
        private int minHours = 1;
    }

    /** Nồm ẩm (INFO): độ ẩm cao và nhiệt độ sát điểm sương. */
    @Data
    public static class Humid {
        /** Độ ẩm tương đối từ mức này (%). */
        private double humidity = 90.0;
        /** Và nhiệt độ − điểm sương không quá mức này (°C). */
        private double dewPointSpread = 1.5;
        /** Số giờ liên tiếp tối thiểu. */
        private int minHours = 3;
        /**
         * Nồm ẩm là hiện tượng của miền Bắc và Bắc Trung Bộ cuối đông - đầu xuân (không khí nóng ẩm gặp bề mặt còn lạnh);
         * nơi khác độ ẩm ~100% về đêm là bình thường nên không cảnh báo. Tháng (1-12) và mã tỉnh áp dụng.
         */
        private List<Integer> months = List.of(1, 2, 3, 4);
        private List<String> regionCodes = List.of("01", "04", "08", "11", "12", "14", "15", "19", "20", "22", "24", "25", "31", "33", "37", "38", "40", "42");
    }

    /** Sương mù (INFO). */
    @Data
    public static class Fog {
        /** Tầm nhìn dưới mức này (m). */
        private double visibility = 1000.0;
        /** Số giờ liên tiếp tối thiểu. */
        private int minHours = 1;
    }

    /**
     * Dông sét theo mức thunderRisk theo giờ của service2. Mùa mưa phía Nam chiều nào cũng có mức HIGH, nên chỉ cảnh báo từ
     * VERY_HIGH (tránh "lờn" cảnh báo; mức HIGH vẫn hiện ở trang Dự báo); DANGER khi giờ VERY_HIGH đó có CAPE &ge; danger-cape
     * hoặc mã thời tiết dông kèm mưa đá (hail-codes).
     */
    @Data
    public static class Thunderstorm {
        /** Mức từ đây trở lên -> THUNDERSTORM (WARNING). */
        private ThunderRisk warningRisk = ThunderRisk.VERY_HIGH;
        /** Giờ có mức từ đây trở lên và (CAPE &ge; dangerCape hoặc mã mưa đá) -> DANGER. */
        private ThunderRisk dangerRisk = ThunderRisk.VERY_HIGH;
        /** CAPE (J/kg) của dông rất mạnh. */
        private double dangerCape = 4000.0;
        /** Mã WMO dông kèm mưa đá. */
        private List<Integer> hailCodes = List.of(96, 99);
        /** Số giờ nguy cơ tối thiểu trong ngày. */
        private int minHours = 1;
    }

    /**
     * Sương muối / băng giá (FROST, WARNING): nhiệt độ giờ ban đêm &le; temp hoặc có tuyết (snowfall &gt; snowfall cm). Ban đêm
     * theo isDay của service2; thiếu isDay thì theo giờ địa phương ngoài [day-start-hour, day-end-hour).
     */
    @Data
    public static class Frost {
        private double temp = 2.0;
        private double snowfall = 0.0;
        private int minHours = 1;
        private int dayStartHour = 6;
        private int dayEndHour = 18;
    }

    /** Biển động (ROUGH_SEA): ngưỡng sóng lấy từ app.marine.warning-height / danger-height. */
    @Data
    public static class RoughSea {
        /** Số giờ liên tiếp tối thiểu. */
        private int minHours = 1;
    }

    /** Mưa giờ đi làm: khung giờ mặc định và ngưỡng kết luận DRY / MAYBE / RAIN. */
    @Data
    public static class Commute {
        /** Khung giờ mặc định "HH:mm-HH:mm" (người dùng / tham số commute ghi đè). */
        private List<String> windows = List.of("07:00-09:00", "17:00-19:00");
        /** Số khung giờ tối đa của tham số commute và PUT /api/v1/geo/favorites/commute (tối thiểu 1). */
        private int maxWindows = 3;
        /** DRY khi xác suất mưa lớn nhất dưới mức này (%) ... */
        private double dryProbability = 30.0;
        /** ... và tổng lượng mưa dưới mức này (mm). */
        private double dryPrecipitation = 0.2;
        /** Không DRY: MAYBE khi xác suất mưa lớn nhất dưới mức này (%), còn lại RAIN. */
        private double rainProbability = 60.0;
    }

    /**
     * Chất lượng không khí (app.air-quality.*, GET /api/v1/map/air-quality/{regionCode}): Open-Meteo Air Quality API (dữ liệu
     * CAMS, miễn phí, ghi công "Open-Meteo / CAMS") tại tâm tỉnh, gọi trong luồng request khi cache hết hạn.
     */
    @Data
    public static class AirQualityProps {
        private String url = "https://air-quality-api.open-meteo.com/v1/air-quality";
        /** Timeout kết nối (không vượt timeout). */
        private Duration connectTimeout = Duration.ofSeconds(3);
        /** Timeout đọc một request (lời gọi nằm trong request của người dùng nên không thử lại). */
        private Duration timeout = Duration.ofSeconds(8);
        /** Dữ liệu một tỉnh lấy cách đây chưa quá khoảng này thì dùng luôn, không gọi Open-Meteo (60 phút: tiết kiệm hạn mức). */
        private Duration cacheTtl = Duration.ofMinutes(60);
        /**
         * TTL bản ghi trên Hazelcast air-quality: Open-Meteo lỗi thì trả bản cũ (stale = true) tối đa chừng này; không còn bản nào
         * -> 503 airQuality.unavailable.
         */
        private Duration staleTtl = Duration.ofHours(6);
        /** Open-Meteo lỗi: không gọi lại cho tỉnh đó trong khoảng này (trả bản cũ / 503 ngay). */
        private Duration retryAfterFailure = Duration.ofMinutes(1);
        /** Số giờ mặc định của hourly khi không truyền hours. */
        private int defaultHours = 24;
        /**
         * hours tối đa (lớn hơn -> bằng mức này, nhỏ hơn 1 -> 1). Mỗi lần gọi lấy max-hours + 1 giờ từ giờ hiện tại để bản cache
         * vẫn đủ giờ khi sang giờ mới; CAMS dự báo khoảng 4–5 ngày, xa hơn Open-Meteo trả null.
         */
        private int maxHours = 72;
        private AqiLevels levels = new AqiLevels();
    }

    /**
     * Ngưỡng US AQI (EPA) của từng mức, là cận trên (tính cả cận) của mức đó; lớn hơn very-unhealthy là HAZARDOUS.
     * Nhãn dịch theo khóa airQuality.level.* (Tốt / Trung bình / Kém / Xấu / Rất xấu / Nguy hại).
     */
    @Data
    public static class AqiLevels {
        /** GOOD: 0–50. */
        private double good = 50;
        /** MODERATE: 51–100. */
        private double moderate = 100;
        /** UNHEALTHY_SENSITIVE: 101–150 (kém, ảnh hưởng nhóm nhạy cảm). */
        private double unhealthySensitive = 150;
        /** UNHEALTHY: 151–200. */
        private double unhealthy = 200;
        /** VERY_UNHEALTHY: 201–300. */
        private double veryUnhealthy = 300;
    }

    /**
     * Dự báo biển (app.marine.*, GET /api/v1/map/marine): Open-Meteo Marine Weather API (sóng, nhiệt độ nước, dòng chảy, mực
     * nước), job mỗi 3 giờ ghi marine_forecasts. Điểm: mỗi tỉnh ven biển (21 tỉnh theo 34 đơn vị hành chính từ 01/07/2025) một
     * điểm ngoài khơi 10-25 km (COAST) + các điểm biển (SEA); mọi điểm đã kiểm tra live 07/10/2026 có đủ số liệu (không null).
     */
    @Data
    public static class MarineProps {
        private String url = "https://marine-api.open-meteo.com/v1/marine";
        private Duration connectTimeout = Duration.ofSeconds(3);
        private Duration timeout = Duration.ofSeconds(20);
        private int retries = 2;
        /** Chờ trước lần thử lại thứ n = n × retryBackoff. */
        private Duration retryBackoff = Duration.ofSeconds(2);
        /** Mỗi 3 giờ, phút thứ 15 (lệch với job dự báo lưới phút thứ 5). */
        private String cron = "0 15 */3 * * *";
        /** Độ dài một lượt (khóa job_locks, cửa sổ "còn mới" khi khởi động): PHẢI bằng chu kỳ của cron. */
        private Duration slot = Duration.ofHours(3);
        private int forecastDays = 7;
        /** Số giờ mặc định của /map/marine/{id} khi không truyền hours. */
        private int defaultHours = 72;
        /** hours tối đa (lớn hơn -> bằng mức này, nhỏ hơn 1 -> 1). */
        private int maxHours = 168;
        /** Sóng từ mức này (m): warning = WARNING ("biển động"); cũng là ngưỡng cảnh báo ROUGH_SEA (WARNING). */
        private double warningHeight = 2.5;
        /** Sóng từ mức này (m): warning = DANGER; ROUGH_SEA mức DANGER. */
        private double dangerHeight = 4.0;
        private SeaStateScale seaState = new SeaStateScale();
        private List<MarinePoint> points = List.of(
                // Điểm ngoài khơi của 21 tỉnh ven biển (ô sóng Open-Meteo thực dùng ghi trong ngoặc).
                MarinePoint.coast("coast-22", "22", 20.85, 107.55),   // ngoài vịnh Bái Tử Long, Quảng Ninh (20.875, 107.542)
                MarinePoint.coast("coast-31", "31", 20.62, 106.95),   // ngoài Đồ Sơn, Hải Phòng (20.625, 106.958)
                MarinePoint.coast("coast-33", "33", 20.40, 106.75),   // ngoài Thái Thụy - Tiền Hải, Hưng Yên (20.375, 106.708)
                MarinePoint.coast("coast-37", "37", 19.98, 106.45),   // ngoài Hải Hậu, Ninh Bình (19.958, 106.458)
                MarinePoint.coast("coast-38", "38", 19.72, 106.05),   // ngoài Sầm Sơn, Thanh Hóa (19.708, 106.042)
                MarinePoint.coast("coast-40", "40", 18.82, 105.88),   // ngoài Cửa Lò, Nghệ An (18.792, 105.875)
                MarinePoint.coast("coast-42", "42", 18.40, 106.10),   // ngoài Thạch Hà, Hà Tĩnh (18.458, 106.125)
                MarinePoint.coast("coast-44", "44", 17.52, 106.78),   // ngoài Đồng Hới, Quảng Trị (17.542, 106.792)
                MarinePoint.coast("coast-46", "46", 16.63, 107.76),   // ngoài Thuận An, Huế (16.708, 107.792)
                MarinePoint.coast("coast-48", "48", 16.08, 108.40),   // ngoài vịnh Đà Nẵng (16.042, 108.458)
                MarinePoint.coast("coast-51", "51", 15.20, 108.98),   // ngoài Sa Kỳ, Quảng Ngãi (15.292, 108.958)
                MarinePoint.coast("coast-52", "52", 13.75, 109.38),   // ngoài Quy Nhơn, Gia Lai (13.792, 109.375)
                MarinePoint.coast("coast-66", "66", 13.08, 109.45),   // ngoài Tuy Hòa, Đắk Lắk (13.042, 109.458)
                MarinePoint.coast("coast-56", "56", 12.20, 109.40),   // ngoài Nha Trang, Khánh Hòa (12.208, 109.375)
                MarinePoint.coast("coast-68", "68", 10.85, 108.25),   // ngoài Phan Thiết, Lâm Đồng (10.875, 108.208)
                MarinePoint.coast("coast-79", "79", 10.25, 107.20),   // ngoài Vũng Tàu, TP. Hồ Chí Minh (10.292, 107.208)
                MarinePoint.coast("coast-82", "82", 10.25, 106.90),   // ngoài Gò Công, Đồng Tháp (10.292, 106.875)
                MarinePoint.coast("coast-86", "86", 9.70, 106.70),    // ngoài Duyên Hải - Ba Tri, Vĩnh Long (9.708, 106.708)
                MarinePoint.coast("coast-92", "92", 9.35, 106.25),    // ngoài Vĩnh Châu, Cần Thơ (9.375, 106.208)
                MarinePoint.coast("coast-96", "96", 9.00, 105.75),    // ngoài Gành Hào, Cà Mau (9.042, 105.708)
                MarinePoint.coast("coast-91", "91", 10.00, 104.85),   // ngoài Rạch Giá, An Giang (10.042, 104.875)
                // Điểm biển (tên dịch theo khóa i18n marine.point.<nameKey>); điểm đảo ghi mã tỉnh quản lý.
                MarinePoint.sea("tonkin-gulf", null, 20.00, 107.50, "tonkinGulf"),
                MarinePoint.sea("east-sea-north", null, 19.00, 115.00, "eastSeaNorth"),
                MarinePoint.sea("east-sea-central", null, 14.00, 114.50, "eastSeaCentral"),
                MarinePoint.sea("east-sea-south", null, 8.50, 110.00, "eastSeaSouth"),
                MarinePoint.sea("hoang-sa", "48", 16.60, 112.00, "hoangSa"),
                MarinePoint.sea("truong-sa", "56", 8.60, 111.80, "truongSa"),
                MarinePoint.sea("con-dao", "79", 8.55, 106.75, "conDao"),
                MarinePoint.sea("gulf-of-thailand", "91", 10.00, 103.60, "gulfOfThailand"));
    }

    /** Cận trên (m, không tính cận) độ cao sóng của từng trạng thái biển; từ very-high trở lên là PHENOMENAL. */
    @Data
    public static class SeaStateScale {
        private double calm = 0.1;
        private double smooth = 0.5;
        private double slight = 1.25;
        private double moderate = 2.5;
        private double rough = 4.0;
        private double veryRough = 6.0;
        private double high = 9.0;
        private double veryHigh = 14.0;
    }

    /** Một điểm dự báo biển: kind COAST (provinceCode = tỉnh ven biển, tên = tên tỉnh) | SEA (tên theo marine.point.&lt;nameKey&gt;). */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MarinePoint {
        private String id;
        private String provinceCode;
        private String kind;
        private double lat;
        private double lon;
        private String nameKey;

        static MarinePoint coast(String id, String provinceCode, double lat, double lon) {
            return new MarinePoint(id, provinceCode, "COAST", lat, lon, null);
        }

        static MarinePoint sea(String id, String provinceCode, double lat, double lon, String nameKey) {
            return new MarinePoint(id, provinceCode, "SEA", lat, lon, nameKey);
        }
    }

    /**
     * Bão / áp thấp nhiệt đới (app.storm.*, GET /api/v1/map/storms) từ GDACS (EC-JRC / Liên Hợp Quốc, không tốn hạn mức
     * Open-Meteo): danh sách sự kiện TC (event-list-url) + đường đi / nón dự báo của lượt mới nhất (track-url). Giữ sự kiện có
     * đường đi cắt hộp box, còn hoạt động hoặc kết thúc chưa quá recent-days.
     */
    @Data
    public static class StormProps {
        private String eventListUrl = "https://www.gdacs.org/gdacsapi/api/events/geteventlist/SEARCH";
        /** GeoJSON đường đi + nón dự báo của một lượt; {eventId}, {episodeId} được thay. */
        private String trackUrl = "https://www.gdacs.org/datareport/resources/TC/{eventId}/geojson_{eventId}_{episodeId}.geojson";
        /** Tham số alertlevel của event list (không truyền thì GDACS chỉ trả Orange / Red). */
        private String alertLevels = "Green;Orange;Red";
        private Duration connectTimeout = Duration.ofSeconds(5);
        private Duration timeout = Duration.ofSeconds(30);
        private int retries = 1;
        private Duration retryBackoff = Duration.ofSeconds(5);
        /** Nghỉ giữa hai lần tải đường đi (tôn trọng máy chủ GDACS). */
        private Duration requestDelay = Duration.ofSeconds(1);
        private String cron = "0 */30 * * * *";
        /** PHẢI bằng chu kỳ của cron. */
        private Duration slot = Duration.ofMinutes(30);
        /** Giữ bão đã tan chưa quá chừng này ngày; cũng là days mặc định của /map/storms. */
        private int recentDays = 7;
        /** days tối đa của /map/storms. */
        private int maxDays = 30;
        /** [minLon, minLat, maxLon, maxLat]: chỉ giữ bão có ít nhất một điểm đường đi trong hộp. */
        private List<Double> box = List.of(95.0, 0.0, 140.0, 30.0);
        /** Lọc nhanh theo vị trí mới nhất trong event list trước khi tải đường đi: [minLon, minLat, maxLon, maxLat]. */
        private List<Double> searchBox = List.of(80.0, -10.0, 180.0, 45.0);
        /** affectsVietnam khi vị trí hiện tại / dự báo cách đất liền VN, Hoàng Sa, Trường Sa không quá chừng này (km) ... */
        private double affectKm = 500;
        /** ... hoặc đi vào Biển Đông (đa giác [lon, lat] gần đúng, gồm cả Vịnh Bắc Bộ). */
        private List<List<Double>> eastSea = List.of(
                List.of(105.7, 19.5), List.of(106.5, 20.8), List.of(108.0, 21.6), List.of(109.7, 21.6), List.of(111.5, 21.5),
                List.of(113.5, 22.2), List.of(115.0, 22.7), List.of(117.0, 23.3), List.of(118.5, 24.0), List.of(120.3, 22.5),
                List.of(121.0, 20.5), List.of(120.6, 18.5), List.of(120.0, 16.0), List.of(119.8, 13.5), List.of(120.3, 11.5),
                List.of(119.0, 10.0), List.of(117.2, 8.0), List.of(116.0, 6.5), List.of(114.0, 4.4), List.of(111.0, 2.0),
                List.of(106.0, 1.5), List.of(104.3, 1.5), List.of(103.5, 4.0), List.of(104.5, 8.5), List.of(106.5, 9.5),
                List.of(107.5, 10.5), List.of(109.0, 11.5), List.of(109.5, 13.0), List.of(109.3, 15.0), List.of(108.5, 16.0),
                List.of(107.0, 17.0), List.of(106.0, 18.5), List.of(105.7, 19.5));
        /** STORM DANGER khi dự báo trong danger-window cách đất liền / Hoàng Sa / Trường Sa không quá chừng này (km). */
        private double dangerKm = 200;
        /** Tỉnh ven biển (và tỉnh quản lý Hoàng Sa / Trường Sa) cách điểm đường đi không quá chừng này (km) nhận cảnh báo STORM. */
        private double regionKm = 300;
        /** STORM WARNING: xét vị trí hiện tại + dự báo trong khoảng này. */
        private Duration warningWindow = Duration.ofHours(72);
        /** STORM DANGER: xét dự báo trong khoảng này. */
        private Duration dangerWindow = Duration.ofHours(48);
        /** to của cảnh báo STORM = mốc cuối thỏa điều kiện + chừng này. */
        private Duration advisoryTail = Duration.ofHours(6);
        private StormCategoryScale category = new StormCategoryScale();
    }

    /** Cận dưới gió duy trì (km/h) của từng cấp bão (thang Việt Nam); dưới tropical-depression là LOW. */
    @Data
    public static class StormCategoryScale {
        /** Áp thấp nhiệt đới (cấp 6-7). */
        private double tropicalDepression = 39;
        /** Bão (cấp 8-9). */
        private double storm = 62;
        /** Bão mạnh (cấp 10-11). */
        private double severeStorm = 89;
        /** Bão rất mạnh (cấp 12-13). */
        private double verySevereStorm = 118;
        /** Siêu bão (từ cấp 14). */
        private double superTyphoon = 150;
    }

    /**
     * Lũ sông (app.flood.*, GET /api/v1/map/floods): Open-Meteo Flood API (GloFAS, ô 0,05°). Job hằng ngày lấy river_discharge
     * (+ max / min của tổ hợp) past-days ngày qua + forecast-days ngày tới; job ngưỡng tính P50 / P90 / P98 từ threshold-years
     * năm lưu lượng ngày cho threshold-batch trạm mỗi lượt (một trạm ~78 lượt gọi: 1.096 ngày / 14), rải trong ngày để không
     * vượt hạn mức. Mức là TƯƠNG ĐỐI theo khí hậu của trạm, không phải báo động chính thức BĐ1-BĐ3.
     */
    @Data
    public static class FloodProps {
        private String url = "https://flood-api.open-meteo.com/v1/flood";
        private Duration connectTimeout = Duration.ofSeconds(3);
        /** Timeout đọc (request lịch sử 3 năm). */
        private Duration timeout = Duration.ofSeconds(30);
        private int retries = 2;
        private Duration retryBackoff = Duration.ofSeconds(5);
        /** Hằng ngày 06:30. */
        private String cron = "0 30 6 * * *";
        /** PHẢI bằng chu kỳ của cron. */
        private Duration slot = Duration.ofHours(24);
        /** Job ngưỡng: mỗi 4 giờ, phút thứ 40 (23 trạm xong trong ~4 ngày, ~470 lượt / ngày). */
        private String thresholdCron = "0 40 */4 * * *";
        /** PHẢI bằng chu kỳ của threshold-cron. */
        private Duration thresholdSlot = Duration.ofHours(4);
        /** Số trạm tính ngưỡng mỗi lượt. */
        private int thresholdBatch = 1;
        private int thresholdYears = 3;
        /** Ngưỡng cũ hơn chừng này thì tính lại. */
        private Duration thresholdRefresh = Duration.ofDays(365);
        /** Nghỉ giữa hai trạm của job ngưỡng (giữ dưới giới hạn 600 lượt / phút của Open-Meteo). */
        private Duration requestDelay = Duration.ofSeconds(15);
        private int pastDays = 7;
        private int forecastDays = 30;
        /** Số ngày tới mặc định / tối đa của /map/floods/{id} (kèm past-days ngày qua). */
        private int defaultDays = 30;
        private int maxDays = 30;
        /** peak của /map/floods và cảnh báo FLOOD xét chừng này ngày từ hôm nay. */
        private int outlookDays = 7;
        /**
         * Trạm sông. Tọa độ đã dò MỘT LẦN (07/10/2026, flood_probe.py, ~1.280 lượt gọi): ô GloFAS có lưu lượng trung bình lớn nhất
         * trong ±0,15° quanh điểm gốc (cửa sổ 01-14/09/2025); "ref" = lưu lượng trung bình đó (m³/s), lưu ở referenceDischarge.
         * Mã tỉnh theo point-in-polygon của ô, trừ ô nằm trên sông là ranh giới tỉnh (ghi chú).
         */
        private List<RiverStationProps> stations = List.of(
                // Gốc 21.04,105.86 (ô gốc chỉ 4,2 m³/s: không nằm trên sông); ref 5612.7
                RiverStationProps.of("hong-ha-noi", "Hà Nội", "Hồng", "01", 20.875, 105.875, 5612.7),
                // Gốc 20.82,105.33 (hạ lưu thủy điện Hòa Bình); ref 2156.7
                RiverStationProps.of("da-hoa-binh", "Hòa Bình", "Đà", "25", 20.975, 105.275, 2156.7),
                // Gốc 22.45,104.05, bán kính 0,10° (gốc Yên Bái 21.70,104.88 rơi sang Phú Thọ); ref 715.6
                RiverStationProps.of("thao-lao-cai", "Lào Cai", "Thao", "15", 22.325, 104.125, 715.6),
                // Gốc 21.82,105.21, bán kính 0,10° (±0,15° rơi xuống Đoan Hùng, Phú Thọ); ref 1098.0
                RiverStationProps.of("lo-tuyen-quang", "Tuyên Quang", "Lô", "08", 21.725, 105.225, 1098.0),
                // Gốc 21.60,105.85; ref 212.7
                RiverStationProps.of("cau-thai-nguyen", "Thái Nguyên", "Cầu", "19", 21.475, 105.925, 212.7),
                // Gốc 21.11,106.30 (Lục Đầu Giang); ref 945.1
                RiverStationProps.of("thai-binh-pha-lai", "Phả Lại", "Thái Bình", "31", 20.975, 106.275, 945.1),
                // Gốc 21.85,106.75; ref 148.9
                RiverStationProps.of("ky-cung-lang-son", "Lạng Sơn", "Kỳ Cùng", "20", 22.025, 106.575, 148.9),
                // Gốc 19.83,105.80 (sau hợp lưu sông Chu); ref 2154.5
                RiverStationProps.of("ma-thanh-hoa", "Thanh Hóa", "Mã", "38", 19.775, 105.875, 2154.5),
                // Gốc 18.70,105.50 (sau hợp lưu sông La); ref 2809.6
                RiverStationProps.of("ca-nam-dan", "Nam Đàn", "Cả", "40", 18.625, 105.625, 2809.6),
                // Gốc 17.88,106.08 (Đồng Tâm); ref 261.8
                RiverStationProps.of("gianh-quang-binh", "Quảng Bình", "Gianh", "44", 17.775, 106.225, 261.8),
                // Gốc 16.75,107.18 (hạ lưu Thạch Hãn - Hiếu); ref 161.0
                RiverStationProps.of("thach-han-quang-tri", "Quảng Trị", "Thạch Hãn", "44", 16.875, 107.125, 161.0),
                // Gốc 16.46,107.56 (Kim Long; ô sau hợp lưu sông Bồ); ref 409.4
                RiverStationProps.of("huong-hue", "Huế", "Hương", "46", 16.575, 107.575, 409.4),
                // Gốc 15.70,108.03 (Nông Sơn; ô ở Giao Thủy); ref 657.6
                RiverStationProps.of("thu-bon-giao-thuy", "Giao Thủy", "Thu Bồn", "48", 15.825, 108.075, 657.6),
                // Gốc 15.08,108.67; ref 286.4
                RiverStationProps.of("tra-khuc-quang-ngai", "Quảng Ngãi", "Trà Khúc", "51", 15.125, 108.825, 286.4),
                // Gốc 13.88,109.03; ref 392.7
                RiverStationProps.of("kon-binh-dinh", "Bình Định", "Kôn", "52", 13.875, 109.175, 392.7),
                // Gốc 13.04,108.98 (Củng Sơn; ô hạ lưu về Tuy Hòa); ref 698.8
                RiverStationProps.of("ba-tuy-hoa", "Tuy Hòa", "Ba", "66", 13.025, 109.125, 698.8),
                // Gốc 12.27,109.03; ref 178.8
                RiverStationProps.of("cai-nha-trang", "Nha Trang", "Cái", "56", 12.275, 109.125, 178.8),
                // Gốc 10.95,106.82, bán kính 0,05° (±0,15° rơi xuống sau hợp lưu sông Sài Gòn); ô trên sông là ranh giới
                // Đồng Nai - TP. Hồ Chí Minh (PIP: 79), gán Đồng Nai; ref 2073.0
                RiverStationProps.of("dong-nai-bien-hoa", "Biên Hòa", "Đồng Nai", "75", 10.875, 106.775, 2073.0),
                // Gốc 11.15,106.47 (Bến Súc; ô ở Thủ Dầu Một); ref 354.8
                RiverStationProps.of("sai-gon-thu-dau-mot", "Thủ Dầu Một", "Sài Gòn", "79", 10.975, 106.625, 354.8),
                // Gốc 10.80,105.24, bán kính 0,05°; ô trên sông là ranh giới An Giang - Đồng Tháp (PIP: 82), gán An Giang
                // (Tân Châu). Lưới GloFAS dồn gần như toàn bộ dòng Mê Kông vào một nhánh; ref 46772.7
                RiverStationProps.of("tien-tan-chau", "Tân Châu", "Tiền", "91", 10.825, 105.275, 46772.7),
                // Gốc 10.05,105.79 (GloFAS dồn dòng chính Mê Kông qua đây). Trạm Hậu - Châu Đốc bị bỏ: ô quanh Châu Đốc chỉ
                // ~311 m³/s (lưới GloFAS không có nhánh sông Hậu ở đó), mở rộng bán kính thì nhảy sang sông Tiền; ref 47464.0
                RiverStationProps.of("hau-can-tho", "Cần Thơ", "Hậu", "92", 9.925, 105.875, 47464.0),
                // Gốc 14.20,107.75 (hạ lưu Yaly); ref 1049.8
                RiverStationProps.of("se-san-ia-grai", "Ia Grai", "Sê San", "52", 14.025, 107.575, 1049.8),
                // Gốc 12.90,107.78 (Bản Đôn); ref 630.2
                RiverStationProps.of("srepok-buon-don", "Buôn Đôn", "Srêpốk", "66", 12.975, 107.625, 630.2));
    }

    /** Một trạm sông: tọa độ ô GloFAS đã dò, referenceDischarge = lưu lượng trung bình lúc dò (m³/s). */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RiverStationProps {
        private String id;
        private String name;
        private String river;
        private String provinceCode;
        private double lat;
        private double lon;
        private Double referenceDischarge;

        static RiverStationProps of(String id, String name, String river, String provinceCode, double lat, double lon,
                                    double referenceDischarge) {
            return new RiverStationProps(id, name, river, provinceCode, lat, lon, referenceDischarge);
        }
    }

    /**
     * Thông báo trong ứng dụng (app.notification.*, /api/v1/notifications): sinh thông báo sau mỗi lượt làm mới cảnh báo (cảnh báo
     * thời tiết, nắng nóng / rét, mưa giờ đi làm), bản tin sáng, thông báo hệ thống của quản trị viên; cài đặt mặc định của người
     * dùng chưa lưu cài đặt.
     */
    @Data
    public static class NotificationProps {
        /** false: không sinh thông báo từ cảnh báo / mưa giờ đi làm / bản tin sáng (API đọc, cài đặt, broadcast vẫn chạy). */
        private boolean dispatchEnabled = true;
        /** Bản tin sáng (DAILY_SUMMARY) cho người bật loại này: mặc định 06:30 hằng ngày (giờ app.weather.timezone). */
        private String dailySummaryCron = "0 30 6 * * *";
        /** Độ dài một lượt bản tin sáng (khóa job_locks): PHẢI bằng chu kỳ của daily-summary-cron. */
        private Duration dailySummarySlot = Duration.ofHours(24);
        /**
         * Giữ thông báo thêm chừng này sau khi hết hiệu lực: expiresAt = hết hiệu lực (cảnh báo: to, mưa giờ đi làm: hết khung giờ,
         * bản tin sáng: hết ngày) + retention; TTL của notification_events và user_notifications.
         */
        private Duration retention = Duration.ofDays(7);
        /** Chỉ báo cảnh báo bắt đầu trong khoảng này kể từ lúc sinh (cảnh báo xa hơn, vd. lũ ngày thứ 5, chờ lượt sau). */
        private Duration advisoryLead = Duration.ofHours(48);
        /** Mưa giờ đi làm (RAIN_ALERT): báo khung giờ bắt đầu trong khoảng này (kết luận RAIN của commute outlook). */
        private Duration rainLead = Duration.ofHours(12);
        /**
         * Thông báo hệ thống (audience ALL) được tạo cho người dùng một cách lười khi lấy danh sách / đếm: chỉ sự kiện tạo sau
         * lúc người dùng lưu cài đặt thông báo lần đầu hoặc trong khoảng này trước hiện tại.
         */
        private Duration systemLookback = Duration.ofDays(7);
        /** Đường dẫn FE của thông báo theo tỉnh (cảnh báo, mưa giờ đi làm, bản tin sáng): link = forecast-link + mã tỉnh. */
        private String forecastLink = "/forecast?region=";
        /** size mặc định / tối đa của GET /api/v1/notifications và /broadcasts (lớn hơn max thì lấy max, nhỏ hơn 1 thì 1). */
        private int defaultPageSize = 20;
        private int maxPageSize = 100;
        private BroadcastProps broadcast = new BroadcastProps();
        private NotificationDefaults defaults = new NotificationDefaults();
        private PushProps push = new PushProps();
    }

    /**
     * Thông báo đẩy tới điện thoại (Firebase Cloud Messaging HTTP v1). Chỉ gửi khi enabled = true VÀ credentials-file trỏ tới
     * file khóa service account của dự án Firebase (biến môi trường FIREBASE_CREDENTIALS_FILE, không commit). Không có thì API
     * đăng ký thiết bị vẫn chạy, chỉ không gửi.
     */
    @Data
    public static class PushProps {
        private boolean enabled = true;
        /** Đường dẫn file JSON khóa service account (Firebase console → Project settings → Service accounts). */
        private String credentialsFile = "";
        /** Trống: lấy project_id trong file khóa. */
        private String projectId = "";
        /** Endpoint gửi, {projectId} được thay. */
        private String sendUrl = "https://fcm.googleapis.com/v1/projects/{projectId}/messages:send";
        /** Kênh thông báo Android (app phải tạo kênh này); trống: kênh mặc định của Firebase. */
        private String androidChannelId = "";
        private Duration connectTimeout = Duration.ofSeconds(3);
        private Duration timeout = Duration.ofSeconds(10);
        /** Thiết bị không đăng ký lại (mở app) trong khoảng này thì bị xóa (TTL user_devices theo lastSeenAt). */
        private Duration deviceTtl = Duration.ofDays(60);
        /** Số thiết bị giữ mỗi người dùng (đăng ký thêm thì bỏ thiết bị lâu không dùng nhất). */
        private int maxDevicesPerUser = 10;
        /** Luồng gửi nền (không chặn job sinh thông báo / API broadcast). */
        private int threads = 2;
        private int queueCapacity = 1000;
    }

    /** Giới hạn thông báo hệ thống do quản trị viên gửi (POST /api/v1/notifications/broadcast). */
    @Data
    public static class BroadcastProps {
        private int titleMaxLength = 200;
        private int contentMaxLength = 2000;
        /** link phải là đường dẫn trong FE (bắt đầu bằng "/", không có khoảng trắng), tối đa chừng này ký tự. */
        private int linkMaxLength = 500;
        /** Thời hạn hiển thị khi không gửi expiresInHours (giờ). */
        private int defaultExpiresInHours = 72;
        /** expiresInHours hợp lệ: 1 tới chừng này. */
        private int maxExpiresInHours = 720;
    }

    /** Cài đặt thông báo mặc định của người dùng chưa lưu (từng trường; trường đã lưu ghi đè). */
    @Data
    public static class NotificationDefaults {
        /** Bật / tắt tổng. */
        private boolean enabled = true;
        /** Bật / tắt từng loại; loại không khai báo coi như tắt. */
        private Map<NotificationType, Boolean> types = defaultTypes();
        /** FAVORITES: tỉnh yêu thích + vị trí mặc định; DEFAULT: chỉ vị trí mặc định. */
        private NotificationScope scope = NotificationScope.FAVORITES;
        /** Mức tối thiểu của cảnh báo (SEVERE_WEATHER, TEMPERATURE_ALERT) được báo. */
        private AdvisoryLevel minLevel = AdvisoryLevel.WARNING;
        private QuietHoursProps quietHours = new QuietHoursProps();

        private static Map<NotificationType, Boolean> defaultTypes() {
            Map<NotificationType, Boolean> m = new EnumMap<>(NotificationType.class);
            m.put(NotificationType.SEVERE_WEATHER, true);
            m.put(NotificationType.TEMPERATURE_ALERT, true);
            m.put(NotificationType.RAIN_ALERT, true);
            m.put(NotificationType.DAILY_SUMMARY, false);
            m.put(NotificationType.SYSTEM, true);
            return m;
        }
    }

    /** Giờ yên lặng mặc định ("HH:mm", giờ app.weather.timezone; start &gt; end là khung qua nửa đêm). */
    @Data
    public static class QuietHoursProps {
        private boolean enabled = false;
        private String start = "22:00";
        private String end = "06:00";
    }

    /**
     * Job đồng bộ chạy tay qua /internal/jobs/{sourceCode}/run (app.jobs.*): mỗi nguồn chỉ nhận một lượt chạy tay trong
     * manual-cooldown trên mọi instance (khóa job_locks "&lt;job&gt;:MANUAL"), lượt chạy dùng executor weatherTaskExecutor.
     */
    @Data
    public static class JobsProps {
        private Duration manualCooldown = Duration.ofMinutes(2);
    }

    /**
     * Thời gian giữ dữ liệu (TTL) của các collection service1 tạo index (app.retention.*); đổi giá trị thì
     * MongoIndexInitializer cập nhật TTL (collMod) khi khởi động. Phải khớp database/mongodb/02_init_weather_db.js.
     */
    @Data
    public static class RetentionProps {
        /**
         * weather_grid_data (time-series, giá trị giờ hiện tại của lưới, dữ liệu huấn luyện AI). Ước lượng: 139 điểm lưới ×
         * 8 lượt/ngày (job 3 giờ) × 365 ngày ≈ 406 nghìn bản ghi × ~230 byte BSON ≈ 93 MB/năm (trên đĩa nhỏ hơn nhờ nén
         * time-series), dưới ngân sách ~1 GB/năm kể cả khi job chạy mỗi giờ (~280 MB/năm) -> mặc định giữ 365 ngày.
         */
        private Duration weatherGridData = Duration.ofDays(365);
        /** user_location_contexts: vị trí gần nhất của người dùng / khách (theo updatedAt). */
        private Duration userLocationContexts = Duration.ofDays(30);
        /** job_locks: khóa lượt chạy job (theo createdAt). */
        private Duration jobLocks = Duration.ofDays(2);
        /** weather_grid_forecast: giờ dự báo đã qua (theo time). */
        private Duration weatherGridForecast = Duration.ofDays(1);
        /** marine_forecasts: theo issuedAt. */
        private Duration marineForecasts = Duration.ofDays(2);
        /** tropical_cyclones: theo updatedAt (vị trí mới nhất). */
        private Duration tropicalCyclones = Duration.ofDays(60);
        /** river_discharge: theo issuedAt. */
        private Duration riverDischarge = Duration.ofDays(7);
    }

    /** Executor "weatherTaskExecutor" chạy lượt nạp thời tiết khi khởi động (không chặn startup). */
    @Data
    public static class ExecutorProps {
        private int coreSize = 1;
        private int maxSize = 2;
        private int queueCapacity = 10;
    }

    /**
     * Tin thời tiết từ báo điện tử (GET /api/v1/news/weather): job đọc RSS theo cron, chỉ lưu tiêu đề / mô tả / ảnh do RSS cung
     * cấp và đường dẫn bài gốc (không lưu toàn văn), giữ retention (TTL theo publishedAt). Điều khoản RSS của từng báo: README.
     */
    @Data
    public static class NewsProps {
        private boolean enabled = true;
        private String cron = "0 */15 * * * *";
        /** Khung khóa job_locks: mỗi khung chỉ một instance đọc RSS. */
        private Duration slot = Duration.ofMinutes(15);
        private Duration connectTimeout = Duration.ofSeconds(5);
        private Duration timeout = Duration.ofSeconds(20);
        private Duration retention = Duration.ofDays(7);
        /** Số bài tối đa API trả. */
        private int maxItems = 100;
        /** Trả link ảnh thu nhỏ do RSS cung cấp (false: không trả ảnh). */
        private boolean showImages = true;
        /** Từ khóa (so khớp có dấu trong tiêu đề) cho kênh filter-by-keyword; là lựa chọn của nhóm, có thể sót / thừa bài. */
        private List<String> keywords = new ArrayList<>();
        private List<NewsFeed> feeds = new ArrayList<>();
    }

    /** Một kênh RSS: source = tên báo hiển thị; filterByKeyword = true khi kênh không riêng về thời tiết. */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NewsFeed {
        private String source;
        private String url;
        private boolean filterByKeyword;
    }
}
