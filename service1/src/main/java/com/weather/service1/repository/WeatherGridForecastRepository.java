package com.weather.service1.repository;

import com.weather.service1.model.WeatherGridForecast;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Truy cập weather_grid_forecast (một bản ghi một điểm một giờ). */
public interface WeatherGridForecastRepository extends MongoRepository<WeatherGridForecast, String>,
        WeatherGridForecastRepositoryCustom {

    /** Dự báo của mọi điểm (lưới + tỉnh) tại một mốc giờ (chỉ đọc pointId, kind, time, issuedAt, metrics). */
    @Query(value = "{ 'time': ?0 }", fields = "{ 'pointId': 1, 'kind': 1, 'time': 1, 'issuedAt': 1, 'metrics': 1 }")
    List<WeatherGridForecast> findAllAtTime(Instant time);

    /** issuedAt của lượt phát hành mới nhất (chỉ đọc trường issuedAt). */
    Optional<IssuedAtView> findFirstByOrderByIssuedAtDesc();

    /** Mốc giờ dự báo xa nhất đang có (chỉ đọc trường time). */
    Optional<TimeView> findFirstByOrderByTimeDesc();

    /** Projection chỉ có issuedAt. */
    interface IssuedAtView {
        Instant getIssuedAt();
    }

    /** Projection chỉ có time. */
    interface TimeView {
        Instant getTime();
    }
}
