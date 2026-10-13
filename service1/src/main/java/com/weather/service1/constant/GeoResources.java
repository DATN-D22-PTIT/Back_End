package com.weather.service1.constant;

/** Đường dẫn classpath của dữ liệu địa lý đóng gói sẵn được nhiều bean dùng chung (seeder, lưới thời tiết, chỉ mục tìm kiếm). */
public final class GeoResources {

    /** Ranh giới 34 tỉnh dùng cho point-in-polygon (seed administrative_boundaries, dựng lưới thời tiết). */
    public static final String PROVINCES_PIP = "geo/pip/provinces-pip.geojson.gz";
    /** Ranh giới 3.321 xã dùng cho point-in-polygon (seed administrative_boundaries). */
    public static final String COMMUNES_PIP = "geo/pip/communes-pip.geojson.gz";
    /** Danh sách địa danh (seed landmarks, chỉ mục tìm kiếm nội bộ). */
    public static final String LANDMARKS = "geo/landmarks.json";
    /**
     * Dải đất liền ven biển của nước láng giềng (Campuchia, Thái Lan, Trung Quốc đại lục + đảo Hải Nam), Natural Earth 1:10m
     * (public domain), dùng khi reverse geocode điểm trên biển (ForeignCoast). Nguồn / giấy phép / cách xử lý ở "metadata" của file.
     */
    public static final String FOREIGN_COAST = "geo/foreign-coast.geojson";

    private GeoResources() {
    }
}
