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

/** Dự báo theo giờ của service2 (collection hourly_forecasts, chỉ đọc) - nguồn baseline ưu tiên số một. */
@Document(collection = MongoCollections.HOURLY_FORECASTS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HourlyForecast {

    @Id
    private ObjectId id;

    private String regionCode;

    private Instant forecastTime;

    private Instant issuedAt;

    private String sourceType;

    private String sourceCode;

    private MetricValues metrics;
}
