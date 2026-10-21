package com.weather.simulation.repository;

import com.weather.simulation.model.ObservedWeatherHistory;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

public interface ObservedWeatherHistoryRepositoryCustom {

    /** Quan trắc theo giờ của các vùng trong [from, to), sắp theo vùng rồi thời điểm tăng dần. */
    List<ObservedWeatherHistory> findHourly(Collection<String> regionCodes, Instant from, Instant to);

    /**
     * Một trang quan trắc theo điều kiện lọc (regionCodes rỗng / null = mọi vùng), sắp theo thời điểm (tăng / giảm) rồi vùng.
     */
    List<ObservedWeatherHistory> findPage(Collection<String> regionCodes, String granularity, Instant from, Instant to,
                                          boolean ascending, long offset, int limit);

    /** Số bản ghi khớp điều kiện lọc của {@link #findPage}. */
    long count(Collection<String> regionCodes, String granularity, Instant from, Instant to);

    /** Duyệt tuần tự (cursor) các bản ghi khớp điều kiện, tối đa {@code limit} bản, sắp theo thời điểm rồi vùng. */
    Stream<ObservedWeatherHistory> stream(Collection<String> regionCodes, String granularity, Instant from, Instant to,
                                          int limit);
}
