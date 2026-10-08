package com.weather.service1.repository;

import com.weather.service1.model.TropicalCyclone;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Truy cập tropical_cyclones (_id = eventid của GDACS). */
public interface TropicalCycloneRepository extends MongoRepository<TropicalCyclone, String>, TropicalCycloneRepositoryCustom {

    /** Bão còn hoạt động hoặc có vị trí mới nhất từ {@code since}, mới nhất trước. */
    List<TropicalCyclone> findByActiveTrueOrUpdatedAtGreaterThanEqualOrderByUpdatedAtDesc(Instant since);

    /** Bão GDACS còn theo dõi. */
    List<TropicalCyclone> findByActiveTrue();

    /** fetchedAt của lượt job mới nhất (chỉ đọc trường fetchedAt). */
    Optional<FetchedAtView> findFirstByOrderByFetchedAtDesc();

    /** Projection chỉ có fetchedAt. */
    interface FetchedAtView {
        Instant getFetchedAt();
    }
}
