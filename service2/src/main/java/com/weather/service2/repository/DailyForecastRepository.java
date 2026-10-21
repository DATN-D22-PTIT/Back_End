package com.weather.service2.repository;

import com.weather.service2.model.DailyForecast;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.List;

public interface DailyForecastRepository extends MongoRepository<DailyForecast, ObjectId>,
        DailyForecastRepositoryCustom {

    /** Các mốc ngày trong [fromDate, toDate] (chuỗi yyyy-MM-dd so sánh được), sắp tăng dần. */
    @Query(value = "{ 'regionCode': ?0, 'forecastDate': { $gte: ?1, $lte: ?2 } }",
            sort = "{ 'forecastDate': 1, 'issuedAt': -1 }")
    List<DailyForecast> findRange(String regionCode, String fromDate, String toDate);

    /**
     * Toàn bộ mốc dự báo ngày của một vùng từ một nguồn, sắp tăng theo ngày rồi issuedAt giảm dần (dựng ảnh chụp cache, không
     * lẫn dự báo nguồn khác).
     */
    List<DailyForecast> findByRegionCodeAndSourceTypeAndSourceCodeOrderByForecastDateAscIssuedAtDesc(
            String regionCode, String sourceType, String sourceCode);
}
