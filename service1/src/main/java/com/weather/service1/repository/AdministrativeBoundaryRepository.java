package com.weather.service1.repository;

import com.weather.service1.model.AdministrativeBoundary;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.List;
import java.util.Optional;

/**
 * Truy cập administrative_boundaries. findAll / findById nạp cả geometry (tới ~259 KB mỗi bản ghi) nên không dùng;
 * dùng các method có projection dưới đây và trong {@link AdministrativeBoundaryRepositoryCustom}.
 */
public interface AdministrativeBoundaryRepository extends MongoRepository<AdministrativeBoundary, String>,
        AdministrativeBoundaryRepositoryCustom {

    /** Chi tiết một đơn vị, không kèm geometry. */
    @Query(value = "{ '_id': ?0 }", fields = "{ 'geometry': 0 }")
    Optional<AdministrativeBoundary> findDetailById(String code);

    /** Chỉ _id và name của các đơn vị theo cấp. */
    @Query(value = "{ 'level': ?0 }", fields = "{ 'name': 1 }")
    List<AdministrativeBoundary> findNamesByLevel(String level);

    long countByLevel(String level);

    long countByLevelAndSourceVersion(String level, String sourceVersion);
}
