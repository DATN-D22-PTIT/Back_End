package com.weather.simulation.repository;

import com.weather.simulation.model.SimulationEvaluation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;

/** Truy cập simulation_evaluations. */
public interface SimulationEvaluationRepository extends MongoRepository<SimulationEvaluation, String> {

    /** Xóa chi tiết đánh giá của các phiên (đánh giá lại / xóa phiên), trả số đã xóa. */
    long deleteBySessionIdIn(Collection<String> sessionIds);
}
