package com.weather.simulation.repository;

import com.weather.simulation.model.ForecastArchive;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface ForecastArchiveRepositoryCustom {

    /**
     * Bản lưu có thể phủ [from, to) của các vùng: startTime trong [from − maxLeadHours, to), sắp issuedAt giảm dần (bản mới
     * nhất trước). Chỉ đọc chuỗi sáu chỉ số mô phỏng.
     */
    List<ForecastArchive> findCandidates(Collection<String> regionCodes, Instant from, Instant to, int maxLeadHours);
}
