package com.weather.simulation.repository;

import com.weather.simulation.model.SimulationResult;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;

/** Truy cập simulation_results. */
public interface SimulationResultRepository extends MongoRepository<SimulationResult, String>,
        SimulationResultRepositoryCustom {

    /** Kết quả của mọi tỉnh tại một giờ. */
    List<SimulationResult> findBySessionIdAndForecastHourOrderByRegionCodeAsc(String sessionId, Instant forecastHour);

    /** Chuỗi kết quả theo giờ của một tỉnh. */
    List<SimulationResult> findBySessionIdAndRegionCodeOrderByForecastHourAsc(String sessionId, String regionCode);

    /** Toàn bộ kết quả của một phiên (đánh giá). */
    List<SimulationResult> findBySessionIdOrderByRegionCodeAscForecastHourAsc(String sessionId);
}
