package com.weather.service1.repository;

import com.weather.service1.model.WeatherGridData;
import com.weather.service1.model.WeatherMetrics;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.repository.Aggregation;
import org.springframework.data.mongodb.repository.Meta;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Truy cập weather_grid_data (time-series). */
public interface WeatherGridDataRepository extends MongoRepository<WeatherGridData, String>, WeatherGridDataRepositoryCustom {

    /** observedAt của bản ghi mới nhất (chỉ đọc trường observedAt). */
    Optional<ObservedAtView> findFirstByOrderByObservedAtDesc();

    /**
     * Bản ghi mới nhất của mỗi điểm lưới có observedAt >= since.
     * allowDiskUse = true: Spring luôn gửi allowDiskUse (mặc định false); true giữ đúng mặc định của server MongoDB
     * (allowDiskUseByDefault, từ 6.0) như khi gọi aggregate trực tiếp qua driver.
     */
    @Meta(allowDiskUse = true)
    @Aggregation(pipeline = {
            "{ '$match': { 'observedAt': { '$gte': ?0 } } }",
            "{ '$sort': { 'observedAt': -1 } }",
            "{ '$group': { '_id': '$meta.gridId', 'observedAt': { '$first': '$observedAt' }, 'metrics': { '$first': '$metrics' } } }"
    })
    List<LatestPerGrid> findLatestPerGridSince(Instant since);

    /** Projection chỉ có observedAt. */
    interface ObservedAtView {
        Instant getObservedAt();
    }

    /** Bản ghi mới nhất của một điểm lưới (kết quả $group, _id = gridId). */
    record LatestPerGrid(@Id String gridId, Instant observedAt, WeatherMetrics metrics) {
    }
}
