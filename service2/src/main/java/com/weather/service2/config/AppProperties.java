package com.weather.service2.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * Cấu hình "app.*" của service2 (vị trí, dự báo, cache, rate limit). Giá trị mặc định dùng được khi không có config server.
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Cache cache = new Cache();
    private Locations locations = new Locations();
    private Forecast forecast = new Forecast();
    private Security security = new Security();

    @Data
    public static class Cache {
        /** false: chỉ dùng cache bộ nhớ, không gọi Hazelcast. */
        private boolean hazelcastEnabled = true;
        /** Sau khi Hazelcast lỗi, bỏ qua cụm trong khoảng này. */
        private Duration retryAfter = Duration.ofSeconds(30);
        private int localMaxEntries = 20_000;
        /** TTL của bản sao trong bộ nhớ khi ghi với TTL mặc định của map trên cụm (ttl null). */
        private Duration localDefaultTtl = Duration.ofHours(1);
        private Cluster cluster = new Cluster();
    }

    /** Địa chỉ cụm "weather-twin" cho Hazelcast client (cùng biến HZ_* với hazelcast-service). */
    @Data
    public static class Cluster {
        private String name = "weather-twin";
        private List<String> members = List.of("127.0.0.1");
        private int port = 5701;
        private int portCount = 3;
    }

    @Data
    public static class Locations {
        private String userAgent = "WeatherTwinAI/1.0 (student capstone; https://github.com/DATN-D22-PTIT/Back_End)";
        /** minLon,minLat,maxLon,maxLat - bounding box nhanh của Việt Nam. */
        private String bbox = "102.1,6.8,117.9,23.4";
        /** Điểm không nằm trong polygon nào: lấy xã gần nhất trong bán kính này (mét), vượt -> LOCATION_NOT_FOUND. */
        private double nearestMaxMeters = 5_000;
        private int searchMinLength = 2;
        private int searchMaxLength = 100;
        private int searchDefaultLimit = 10;
        private int searchMaxLimit = 20;
        /** Số địa điểm xem gần đây giữ mỗi user. */
        private int recentMax = 10;
        private Duration resolveCacheTtl = Duration.ofHours(24);
        private Duration searchCacheTtl = Duration.ofHours(1);
        private Duration recentCacheTtl = Duration.ofMinutes(10);
    }

    @Data
    public static class Forecast {
        private String openMeteoUrl = "https://api.open-meteo.com/v1/forecast";
        private String archiveUrl = "https://archive-api.open-meteo.com/v1/archive";
        private String timezone = "Asia/Ho_Chi_Minh";
        private Duration timeout = Duration.ofSeconds(10);
        private Duration connectTimeout = Duration.ofSeconds(3);
        private int retries = 2;
        private Duration retryBackoff = Duration.ofSeconds(1);
        private int defaultHours = 24;
        private int maxHours = 72;
        private List<Integer> daysOptions = List.of(7, 10);
        private int defaultDays = 7;
        private Duration hourlyCacheTtl = Duration.ofMinutes(15);
        private Duration dailyCacheTtl = Duration.ofMinutes(45);
        private Duration compareCacheTtl = Duration.ofMinutes(30);
        /** Số ngày dự báo lấy từ Open-Meteo (forecast_days; tối đa của days-options). */
        private int forecastDays = 10;
        /**
         * Tỉnh (mã 2 chữ số): bản dự báo cũ hơn khoảng này (nạp lại thất bại) thì trả kèm meta.stale = true.
         * Phải lớn hơn refresh-window.
         */
        private Duration staleAfter = Duration.ofMinutes(270);
        /** Như stale-after, cho xã / phường (mã 5 chữ số). Phải lớn hơn commune-refresh-window. */
        private Duration communeStaleAfter = Duration.ofMinutes(420);
        /** Tỉnh: khoảng tối thiểu giữa hai lượt gọi Open-Meteo cho cùng một vùng (dự báo). */
        private Duration refreshWindow = Duration.ofMinutes(180);
        /** Xã / phường: khoảng tối thiểu giữa hai lượt gọi Open-Meteo (nhiều điểm, ít người xem nên thưa hơn tỉnh). */
        private Duration communeRefreshWindow = Duration.ofMinutes(360);
        private int conditionWindowStartHour = 6;
        private int conditionWindowEndHour = 18;
        private boolean observationEnabled = true;
        /** Job quan trắc mỗi 6 giờ (phút 20); observation-slot phải bằng chu kỳ cron. */
        private String observationCron = "0 20 */6 * * *";
        private Duration observationSlot = Duration.ofHours(6);
        private int observationBackfillDays = 2;
        private Trend trend = new Trend();
        private Thunder thunder = new Thunder();
        /** Rate limiter + circuit breaker cho Open-Meteo (gọi nguồn ngoài). */
        private int requestsPerSecond = 5;
        private CircuitBreakerProps circuitBreaker = new CircuitBreakerProps();
    }

    /** Circuit breaker cho Open-Meteo (đếm theo số lần gọi). */
    @Data
    public static class CircuitBreakerProps {
        private int slidingWindowSize = 10;
        private int minimumNumberOfCalls = 5;
        private float failureRateThreshold = 50;
        private Duration slowCallDurationThreshold = Duration.ofSeconds(5);
        private float slowCallRateThreshold = 80;
        private Duration waitDurationInOpenState = Duration.ofSeconds(60);
        private int permittedNumberOfCallsInHalfOpenState = 2;
    }

    /**
     * Ngưỡng heuristic nguy cơ dông theo giờ (thunderRisk): CAPE (J/kg) cho mức cơ sở LOW / MODERATE / HIGH / VERY_HIGH
     * (dưới cape-low: NONE); lifted index (LI) càng âm khí quyển càng bất ổn: LI ≤ raise-one-lifted-index nâng 1 mức,
     * ≤ raise-two-lifted-index nâng 2 mức (tối đa VERY_HIGH); xác suất mưa (0..1) dưới low-precipitation-probability thì tối
     * đa LOW. Mã thời tiết WMO 95 (dông) nâng ít nhất HIGH, 96 / 99 (dông kèm mưa đá) là VERY_HIGH.
     */
    @Data
    public static class Thunder {
        private double capeLow = 300;
        private double capeModerate = 1000;
        private double capeHigh = 2500;
        private double capeVeryHigh = 3500;
        private double raiseOneLiftedIndex = -2;
        private double raiseTwoLiftedIndex = -6;
        private double lowPrecipitationProbability = 0.2;
    }

    /** Ngưỡng epsilon xác định trend FLAT theo từng chỉ số (UC2.5). */
    @Data
    public static class Trend {
        private double tempEpsilon = 0.5;
        private double humidityEpsilon = 2.0;
        private double precipEpsilon = 0.1;
        private double windEpsilon = 0.5;
        private double pressureEpsilon = 0.5;
    }

    @Data
    public static class Security {
        private RateLimit rateLimit = new RateLimit();
    }

    @Data
    public static class RateLimit {
        private boolean enabled = true;
        private int requestsPerSecond = 20;
    }
}
