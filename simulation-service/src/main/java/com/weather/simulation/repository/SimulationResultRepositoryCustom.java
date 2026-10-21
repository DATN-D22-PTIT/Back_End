package com.weather.simulation.repository;

import com.weather.simulation.model.SimulationResult;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

public interface SimulationResultRepositoryCustom {

    /** Các giờ có kết quả của phiên (không trùng), tăng dần. */
    List<Instant> findTimeline(String sessionId);

    /** Xóa kết quả của các phiên, trả số đã xóa. */
    long deleteBySessionIds(Collection<String> sessionIds);

    /** Duyệt tuần tự (cursor) kết quả của phiên (regionCodes rỗng / null = mọi tỉnh), sắp theo giờ rồi tỉnh. */
    Stream<SimulationResult> stream(String sessionId, Collection<String> regionCodes, int limit);
}
