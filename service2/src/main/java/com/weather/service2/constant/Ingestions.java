package com.weather.service2.constant;

/**
 * Giá trị dùng khi ghi nhật ký thu thập (raw_weather_ingestions) và trạng thái nguồn (weather_data_sources), khớp validator
 * trong database/mongodb/02_init_weather_db.js và cách service1 ghi.
 */
public final class Ingestions {

    /** raw_weather_ingestions.status. */
    public static final String PROCESSED = "PROCESSED";
    public static final String FAILED = "FAILED";

    /** raw_weather_ingestions.dataType: bảng số liệu (quan trắc theo giờ) / JSON (phản hồi dự báo). */
    public static final String TYPE_TABLE = "TABLE";
    public static final String TYPE_JSON = "JSON";

    /** weather_data_sources.status. */
    public static final String SOURCE_ACTIVE = "ACTIVE";
    public static final String SOURCE_INACTIVE = "INACTIVE";
    public static final String SOURCE_ERROR = "ERROR";

    /** raw_weather_ingestions.content.service. */
    public static final String SERVICE = "service2";

    /** Độ dài tối đa của errorMessage. */
    public static final int MAX_ERROR_LENGTH = 500;

    private Ingestions() {
    }
}
