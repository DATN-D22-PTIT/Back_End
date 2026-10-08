package com.weather.service1.constant;

/** Tên các IMap Hazelcast (cụm "weather-twin") mà service1 dùng; TTL mặc định cấu hình ở hazelcast-service. */
public final class CacheNames {

    /**
     * Ảnh chụp thời tiết: "snapshot:regions" + mỗi mã vùng (hiện tại 15 phút), "snapshot:grid" (lưới giờ hiện tại),
     * "snapshot:forecast:&lt;epoch giây của giờ&gt;" (dự báo lưới + điểm tỉnh của một giờ, TTL app.weather.grid-cache-ttl).
     */
    public static final String WEATHER_CURRENT = "weather-current";
    public static final String MAP_SEARCH = "map-search";
    public static final String GEOCODE_REVERSE = "geocode-reverse";
    public static final String BOUNDARIES = "boundaries";
    /**
     * Cảnh báo 48 giờ tới của 34 tỉnh (đã đánh giá, chưa dịch). Không khai báo riêng trên hazelcast-service (dùng cấu hình
     * map mặc định); mỗi bản ghi mang TTL app.advisory.cache-ttl.
     */
    public static final String ADVISORIES = "advisories";
    /**
     * Chất lượng không khí theo giờ của từng tỉnh (khóa: mã tỉnh, giá trị AirQualitySeries). Không khai báo riêng trên
     * hazelcast-service; mỗi bản ghi mang TTL app.air-quality.stale-ttl (độ mới do app.air-quality.cache-ttl quyết định).
     */
    public static final String AIR_QUALITY = "air-quality";

    private CacheNames() {
    }
}
