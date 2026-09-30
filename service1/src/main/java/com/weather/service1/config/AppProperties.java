package com.weather.service1.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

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
    }

    @Data
    public static class MapProps {
        private int communeMinZoom = 9;
        private Basemap basemap = new Basemap();
        private Radar radar = new Radar();
    }

    @Data
    public static class Basemap {
        private String provider = "openfreemap";
        private String lightStyleUrl = "https://tiles.openfreemap.org/styles/positron";
        private String darkStyleUrl = "https://tiles.openfreemap.org/styles/dark";
        private int nativeMaxZoom = 14;
        private Duration styleCacheTtl = Duration.ofHours(24);
        private Duration fetchTimeout = Duration.ofSeconds(10);
        private String attribution = "<a href=\"https://openfreemap.org\" target=\"_blank\" rel=\"noopener\">OpenFreeMap</a>"
                + " © <a href=\"https://www.openmaptiles.org/\" target=\"_blank\" rel=\"noopener\">OpenMapTiles</a>"
                + " Dữ liệu © <a href=\"https://www.openstreetmap.org/copyright\" target=\"_blank\" rel=\"noopener\">OpenStreetMap</a>";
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
        private Upstream photon = new Upstream("https://photon.komoot.io", 2, Duration.ofSeconds(3));
        private Upstream nominatim = new Upstream("https://nominatim.openstreetmap.org", 1, Duration.ofSeconds(8));

        public Geo() {
            // /geo/search (Enter) và reverse chờ tối đa 2 s để lấy lượt Nominatim thay vì bỏ qua ngay.
            nominatim.setMaxWait(Duration.ofSeconds(2));
        }
    }

    @Data
    public static class Upstream {
        private boolean enabled = true;
        private String baseUrl;
        private int requestsPerSecond;
        /** Timeout đọc (và tổng) của một request. */
        private Duration timeout;
        /** Timeout kết nối (ngắn: nguồn không tới được thì lui về kết quả nội bộ nhanh). */
        private Duration connectTimeout = Duration.ofMillis(1500);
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
        private int maxLocationsPerRequest = 100;
        private Duration timeout = Duration.ofSeconds(10);
        private int retries = 2;
        private Duration staleAfter = Duration.ofMinutes(45);
    }
}
