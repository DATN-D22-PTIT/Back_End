package com.weather.service1.repository;

import com.weather.service1.model.WeatherGridData;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

@RequiredArgsConstructor
public class WeatherGridDataRepositoryCustomImpl implements WeatherGridDataRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void insertAll(List<WeatherGridData> records) {
        // MongoTemplate.insert(Collection) ghi có thứ tự, nên dùng bulk UNORDERED.
        mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, WeatherGridData.class).insert(records).execute();
    }
}
