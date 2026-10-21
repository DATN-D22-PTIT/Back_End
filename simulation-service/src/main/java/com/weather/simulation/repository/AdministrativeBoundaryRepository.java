package com.weather.simulation.repository;

import com.weather.simulation.model.AdministrativeBoundary;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.Collection;
import java.util.List;

/** Đọc administrative_boundaries (bỏ geometry: bản ghi tới vài trăm KB). */
public interface AdministrativeBoundaryRepository extends MongoRepository<AdministrativeBoundary, String>,
        AdministrativeBoundaryRepositoryCustom {

    /** Toàn bộ đơn vị một cấp (bỏ geometry). */
    @Query(value = "{ 'level': ?0 }", fields = "{ 'geometry': 0 }")
    List<AdministrativeBoundary> findMetaByLevel(String level);

    /** Các đơn vị theo mã (bỏ geometry). */
    @Query(value = "{ '_id': { '$in': ?0 } }", fields = "{ 'geometry': 0 }")
    List<AdministrativeBoundary> findMetaByIdIn(Collection<String> ids);
}
