package com.weather.service2.constant;

/**
 * Tên các IMap Hazelcast (cụm "weather-twin") mà service2 dùng. TTL luôn được truyền khi ghi (GeoCache.put),
 * nên không phụ thuộc cấu hình map trên member; "forecast-hourly" đã có sẵn TTL 1800s ở hazelcast-service.
 */
public final class CacheNames {

    public static final String HOURLY_FORECAST = "forecast-hourly";
    public static final String DAILY_FORECAST = "forecast-daily";
    public static final String COMPARE = "forecast-compare";
    public static final String LOCATIONS_SEARCH = "locations-search";
    public static final String LOCATIONS_RESOLVE = "locations-resolve";

    /**
     * Tiền tố khóa của ảnh chụp dự báo / đối chiếu (forecast-hourly, forecast-daily, forecast-compare). Đổi khi hình dạng
     * ảnh chụp (HourlyForecastSnapshot, DailyForecastSnapshot, CompareSnapshot, WeatherMetrics, DailyMetrics) đổi: bản cũ
     * còn trên cụm (do instance cũ ghi) nằm dưới khóa khác nên không bị đọc nhầm, tự hết hạn theo TTL.
     */
    public static final String SNAPSHOT_KEY_PREFIX = "v2:";

    private CacheNames() {
    }
}
