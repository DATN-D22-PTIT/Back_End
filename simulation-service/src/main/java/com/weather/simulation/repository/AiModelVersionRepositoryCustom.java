package com.weather.simulation.repository;

import com.weather.simulation.model.AiModelVersion;

import java.time.Instant;
import java.util.List;

public interface AiModelVersionRepositoryCustom {

    /** Danh sách model theo mục đích / trạng thái (null = không lọc), mới tạo trước. */
    List<AiModelVersion> search(String purpose, String status);

    /** Chuyển mọi bản DEPLOYED khác {@code exceptId} của cùng mục đích sang RETIRED. Trả số bản đã đổi. */
    long retireDeployed(String purpose, String exceptId, Instant now);
}
