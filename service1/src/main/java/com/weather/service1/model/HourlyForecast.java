package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Dự báo một giờ của một vùng trong một lượt phát hành (collection hourly_forecasts). service1 ghi dự báo Open-Meteo của
 * 34 tỉnh: sourceType = EXTERNAL_API, sourceCode = OPEN_METEO, không có modelVersionId (chỉ dành cho AI_MODEL).
 * <p>Index (config/MongoIndexInitializer, cùng tên với database/mongodb/02_init_weather_db.js): ux_hourly_forecast unique
 * (regionCode, forecastTime, issuedAt, sourceType, sourceCode, modelVersionId), ix_hourly_latest (regionCode, forecastTime,
 * issuedAt -1).
 */
@Document(collection = MongoCollections.HOURLY_FORECASTS)
@Getter
@Setter
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class HourlyForecast {

    public static final String SOURCE_EXTERNAL_API = "EXTERNAL_API";
    public static final String SOURCE_AI_MODEL = "AI_MODEL";

    /** ObjectId do MongoDB sinh khi upsert. */
    @Id
    private String id;

    private String regionCode;

    /** Mốc giờ dự báo (UTC). */
    private Instant forecastTime;

    /** Lượt phát hành: mốc bắt đầu lượt job đã nạp bản dự báo này. */
    private Instant issuedAt;

    private ForecastMetrics metrics;

    /** AI_MODEL | EXTERNAL_API. */
    private String sourceType;

    /** Mã nguồn (weather_data_sources._id), bắt buộc với EXTERNAL_API. */
    private String sourceCode;

    /** Phiên bản mô hình, chỉ có với AI_MODEL (service1 không ghi). */
    private String modelVersionId;

    private Instant createdAt;
}
