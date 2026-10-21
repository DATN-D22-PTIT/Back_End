package com.weather.simulation.repository;

import com.weather.simulation.model.SimulationSession;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

/** Truy cập simulation_sessions. */
public interface SimulationSessionRepository extends MongoRepository<SimulationSession, String>,
        SimulationSessionRepositoryCustom {

    List<SimulationSession> findByScenarioId(String scenarioId);

    /** Có phiên nào dùng model này không (chặn xóa model). */
    boolean existsByModelVersionId(String modelVersionId);
}
