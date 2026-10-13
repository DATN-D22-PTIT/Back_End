package com.weather.service1.repository;

import com.weather.service1.model.MarineForecast;
import org.springframework.data.mongodb.repository.Aggregation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Truy cập marine_forecasts (_id = mã điểm). */
public interface MarineForecastRepository extends MongoRepository<MarineForecast, String>, MarineForecastRepositoryCustom {

    /** Mọi điểm, hourly chỉ giữ các giờ trong [from, to), không đọc daily (danh sách điểm, cảnh báo biển động). */
    @Aggregation(pipeline = {
            "{ '$project': { 'provinceCode': 1, 'kind': 1, 'lat': 1, 'lon': 1, 'gridLat': 1, 'gridLon': 1, 'issuedAt': 1, "
                    + "'hourly': { '$filter': { 'input': '$hourly', 'as': 'h', "
                    + "'cond': { '$and': [ { '$gte': [ '$$h.time', ?0 ] }, { '$lt': [ '$$h.time', ?1 ] } ] } } } } }"
    })
    List<MarineForecast> findAllWithHoursBetween(Instant from, Instant to);

    /** issuedAt của lượt mới nhất (chỉ đọc trường issuedAt). */
    Optional<IssuedAtView> findFirstByOrderByIssuedAtDesc();

    /** Xóa điểm không còn trong cấu hình. */
    void deleteByIdNotIn(Collection<String> ids);

    /** Projection chỉ có issuedAt. */
    interface IssuedAtView {
        Instant getIssuedAt();
    }
}
