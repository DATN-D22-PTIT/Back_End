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
    /** Giá trị mới nhất của một lớp tại các điểm lưới (bản đồ nhiệt), tương đối với {@link #MAP_WEATHER}. */
    public static final String MAP_WEATHER_GRID = "/grid";
    /** Style basemap đã vá, tương đối với {@link #MAP}. */
    public static final String MAP_STYLE = "/style.json";
    /** Cảnh báo 48 giờ tới (34 tỉnh; /{regionCode}: một tỉnh kèm mưa giờ đi làm). */
    public static final String MAP_ADVISORIES = MAP + "/advisories";
    /** Địa điểm yêu thích của người dùng đăng nhập, tương đối với {@link #GEO}. */
    public static final String GEO_FAVORITES = "/favorites";
    /** Khung giờ đi làm / tan làm của người dùng, tương đối với {@link #GEO}. */
    public static final String GEO_FAVORITES_COMMUTE = GEO_FAVORITES + "/commute";

    private ApiPaths() {
    }
}
