package com.weather.service2.repository;

import com.weather.service2.model.AdministrativeBoundary;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AdministrativeBoundaryRepository extends MongoRepository<AdministrativeBoundary, String>,
        AdministrativeBoundaryRepositoryCustom {

    /** Chi tiết địa điểm, bỏ geometry (bản ghi tới ~259 KB). */
    @Query(value = "{ '_id': ?0 }", fields = "{ 'geometry': 0 }")
    Optional<AdministrativeBoundary> findDetailById(String id);

    /** Chi tiết nhiều địa điểm trong một truy vấn (bỏ geometry); mã không tồn tại thì không có trong kết quả. */
    @Query(value = "{ '_id': { $in: ?0 } }", fields = "{ 'geometry': 0 }")
    List<AdministrativeBoundary> findDetailsByIds(Collection<String> ids);

    /** Toàn bộ đơn vị một cấp (bỏ geometry) - dùng cho job quan trắc. */
    @Query(value = "{ 'level': ?0 }", fields = "{ 'geometry': 0 }")
    List<AdministrativeBoundary> findMetaByLevel(String level);
}
