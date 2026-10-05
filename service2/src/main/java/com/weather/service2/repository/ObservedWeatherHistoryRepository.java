package com.weather.service2.repository;

import com.weather.service2.model.ObservedWeatherHistory;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy vấn time-series observed_weather_history (chỉ insert / đọc, không update-xóa từng bản ghi). */
public interface ObservedWeatherHistoryRepository extends MongoRepository<ObservedWeatherHistory, ObjectId>,
        ObservedWeatherHistoryRepositoryCustom {
}
