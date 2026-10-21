package com.weather.simulation.model;

import com.weather.simulation.constant.MongoCollections;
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
 * Quan trắc thực tế (collection time-series observed_weather_history, service2 / script backfill ghi, chỉ đọc ở đây).
 * meta = { regionCode, granularity ("HOURLY"|"DAILY"), sourceCode (OPEN_METEO_ARCHIVE; bản cũ OPEN_METEO) }.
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

    private MetricValues metrics;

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
