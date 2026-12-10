package com.weather.simulation.repository;

import java.util.Optional;
import com.weather.simulation.model.SimulationScenario;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy cập simulation_scenarios. */
public interface SimulationScenarioRepository extends MongoRepository<SimulationScenario, String> {

    /** Kịch bản của một người tạo (phân trang, sắp theo pageable). */
    Page<SimulationScenario> findByCreatedBy(String createdBy, Pageable pageable);

    /** Kịch bản của người tạo cho một đợt thời tiết với đúng độ mạnh này. */
    Optional<SimulationScenario> findFirstByCreatedByAndEventEventIdAndEventStrength(String createdBy, String eventId,
                                                                                   double strength);
}
