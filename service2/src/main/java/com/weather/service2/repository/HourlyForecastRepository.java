package com.weather.service2.repository;

import com.weather.service2.model.HourlyForecast;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;

public interface HourlyForecastRepository extends MongoRepository<HourlyForecast, ObjectId>,
        HourlyForecastRepositoryCustom {

    /** Các mốc dự báo trong khoảng [from, to], sắp tăng dần theo thời điểm (dedupe issuedAt ở tầng service). */
    List<HourlyForecast> findByRegionCodeAndForecastTimeBetweenOrderByForecastTimeAscIssuedAtDesc(
            String regionCode, Instant from, Instant to);

    /**
     * Toàn bộ mốc dự báo của một vùng từ một nguồn (sourceType + sourceCode), sắp tăng theo thời điểm rồi issuedAt giảm dần
     * (mốc đầu của mỗi thời điểm là lượt phát hành mới nhất) - dùng dựng ảnh chụp cache, không lẫn dự báo nguồn khác (AI).
     */
    List<HourlyForecast> findByRegionCodeAndSourceTypeAndSourceCodeOrderByForecastTimeAscIssuedAtDesc(
            String regionCode, String sourceType, String sourceCode);
}
