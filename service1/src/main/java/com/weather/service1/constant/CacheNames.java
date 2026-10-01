package com.weather.service1.constant;

/** Tên các IMap Hazelcast (cụm "weather-twin") mà service1 dùng; TTL mặc định cấu hình ở hazelcast-service. */
public final class CacheNames {

    public static final String WEATHER_CURRENT = "weather-current";
    public static final String MAP_SEARCH = "map-search";
    public static final String GEOCODE_REVERSE = "geocode-reverse";
    public static final String BOUNDARIES = "boundaries";

    private CacheNames() {
    }
}
