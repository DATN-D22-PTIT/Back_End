package com.weather.simulation.repository;

import com.weather.simulation.model.AiModelVersion;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

/** Truy cập ai_model_versions. */
public interface AiModelVersionRepository extends MongoRepository<AiModelVersion, String>, AiModelVersionRepositoryCustom {

    boolean existsByNameAndVersion(String name, String version);

    Optional<AiModelVersion> findByNameAndVersion(String name, String version);

    /** Bản đang triển khai mới nhất của một mục đích (bình thường chỉ có một). */
    Optional<AiModelVersion> findFirstByPurposeAndStatusOrderByDeployedAtDesc(String purpose, String status);
}
