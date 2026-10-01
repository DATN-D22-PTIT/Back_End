package com.weather.service1.constant;

/**
 * Đường dẫn API của service1, dùng chung giữa controller và URL trả cho frontend (vd. URL style basemap trong
 * /api/v1/map/config) để hai nơi không lệch nhau khi đổi route.
 */
public final class ApiPaths {

    public static final String GEO = "/api/v1/geo";
    public static final String MAP = "/api/v1/map";
    public static final String MAP_BOUNDARIES = MAP + "/boundaries";
    public static final String MAP_WEATHER = MAP + "/weather";
    /** Style basemap đã vá, tương đối với {@link #MAP}. */
    public static final String MAP_STYLE = "/style.json";

    private ApiPaths() {
    }
}
