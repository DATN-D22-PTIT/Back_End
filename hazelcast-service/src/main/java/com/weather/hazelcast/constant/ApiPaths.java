package com.weather.hazelcast.constant;

/** Đường dẫn API của hazelcast-service (gateway định tuyến /api/v1/cache/** tới service này). */
public final class ApiPaths {

    public static final String CACHE = "/api/v1/cache";
    /** Trạng thái cụm (public), tương đối với {@link #CACHE}. */
    public static final String CACHE_HEALTH = "/health";
    /** Thống kê / xóa dữ liệu map (chỉ ADMIN), tương đối với {@link #CACHE}. */
    public static final String CACHE_MAPS = "/maps";

    private ApiPaths() {
    }
}
