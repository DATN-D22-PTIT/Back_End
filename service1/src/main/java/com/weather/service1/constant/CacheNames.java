package com.weather.service1.constant;

/** Tên các IMap Hazelcast (cụm "weather-twin") mà service1 dùng; TTL mặc định cấu hình ở hazelcast-service. */
public final class CacheNames {

    public static final String WEATHER_CURRENT = "weather-current";
    public static final String MAP_SEARCH = "map-search";
    public static final String GEOCODE_REVERSE = "geocode-reverse";
    public static final String BOUNDARIES = "boundaries";
    /**
     * Cảnh báo 48 giờ tới của 34 tỉnh (đã đánh giá, chưa dịch). Không khai báo riêng trên hazelcast-service (dùng cấu hình
     * map mặc định); mỗi bản ghi mang TTL app.advisory.cache-ttl.
     */
    public static final String ADVISORIES = "advisories";

    private CacheNames() {
    }
}
