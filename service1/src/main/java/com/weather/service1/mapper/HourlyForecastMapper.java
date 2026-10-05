package com.weather.service1.mapper;

import com.weather.service1.client.OpenMeteoClient;
import com.weather.service1.model.HourlyForecast;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Chuyển dự báo theo giờ của nguồn ngoài (kết quả Open-Meteo) -> bản ghi hourly_forecasts. */
@Component
public class HourlyForecastMapper {

    /** Một mốc giờ của vùng {@code regionCode} trong lượt phát hành {@code issuedAt} (sourceType EXTERNAL_API, không có modelVersionId). */
    public HourlyForecast toModel(String regionCode, OpenMeteoClient.HourlyPoint point, Instant issuedAt, String sourceCode,
                                  Instant createdAt) {
        return HourlyForecast.builder()
                .regionCode(regionCode)
                .forecastTime(point.time())
                .issuedAt(issuedAt)
                .metrics(point.metrics())
                .sourceType(HourlyForecast.SOURCE_EXTERNAL_API)
                .sourceCode(sourceCode)
                .createdAt(createdAt)
                .build();
    }
}
