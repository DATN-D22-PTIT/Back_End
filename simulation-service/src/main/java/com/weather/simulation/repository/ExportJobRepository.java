package com.weather.simulation.repository;

import com.weather.simulation.model.ExportJob;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy cập export_jobs. */
public interface ExportJobRepository extends MongoRepository<ExportJob, String>, ExportJobRepositoryCustom {

    Page<ExportJob> findByRequestedBy(String requestedBy, Pageable pageable);
}
