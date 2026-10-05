package com.weather.service2.model;

import com.weather.service2.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Quan trắc thực tế theo thời gian, collection time-series observed_weather_history.
 * meta = { regionCode, granularity ("HOURLY"|"DAILY"), sourceCode }.
 */
@Document(collection = MongoCollections.OBSERVED_WEATHER_HISTORY)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ObservedWeatherHistory {

    @Id
    private ObjectId id;

    private Instant observedAt;

    private Meta meta;

    private WeatherMetrics metrics;

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Meta {
        private String regionCode;
        private String granularity;
        private String sourceCode;
    }
}
