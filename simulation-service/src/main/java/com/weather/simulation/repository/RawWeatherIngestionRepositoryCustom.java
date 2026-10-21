package com.weather.simulation.repository;

import com.weather.simulation.model.RawWeatherIngestion;
import com.weather.simulation.repository.support.IngestionFilter;
import com.weather.simulation.repository.support.IngestionStats;
import com.weather.simulation.repository.support.LastIngestion;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public interface RawWeatherIngestionRepositoryCustom {

    /** Một trang theo điều kiện lọc, sắp collectedAt giảm dần. */
    List<RawWeatherIngestion> findPage(IngestionFilter filter, long offset, int limit);

    long count(IngestionFilter filter);

    /** Thống kê theo trạng thái và theo nguồn trong [from, to) (null = không giới hạn). */
    IngestionStats summarize(Instant from, Instant to);

    /** Lượt thu thập gần nhất của từng nguồn (khóa = sourceCode). */
    Map<String, LastIngestion> findLastBySource();

    /** Duyệt tuần tự (cursor) theo điều kiện lọc, tối đa {@code limit} bản, sắp collectedAt giảm dần. */
    Stream<RawWeatherIngestion> stream(IngestionFilter filter, int limit);
}
