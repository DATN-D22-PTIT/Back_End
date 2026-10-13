package com.weather.service1.repository;

import com.weather.service1.model.RiverDischarge;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

/** Truy cập river_discharge (_id = mã trạm). */
public interface RiverDischargeRepository extends MongoRepository<RiverDischarge, String>, RiverDischargeRepositoryCustom {

    /** issuedAt của lượt mới nhất (chỉ đọc trường issuedAt). */
    Optional<IssuedAtView> findFirstByOrderByIssuedAtDesc();

    /** Xóa trạm không còn trong cấu hình. */
    void deleteByIdNotIn(Collection<String> ids);

    /** Projection chỉ có issuedAt. */
    interface IssuedAtView {
        Instant getIssuedAt();
    }
}
