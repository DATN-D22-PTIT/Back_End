package com.weather.simulation.repository;

import com.weather.simulation.constant.DataConstants;
import com.weather.simulation.model.AiModelVersion;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class AiModelVersionRepositoryCustomImpl implements AiModelVersionRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public List<AiModelVersion> search(String purpose, String status) {
        Criteria c = new Criteria();
        if (purpose != null) {
            c = c.and("purpose").is(purpose);
        }
        if (status != null) {
            c = c.and("status").is(status);
        }
        return mongoTemplate.find(query(c).with(Sort.by(Sort.Direction.DESC, "createdAt")), AiModelVersion.class);
    }

    @Override
    public long retireDeployed(String purpose, String exceptId, Instant now) {
        Query q = query(where("purpose").is(purpose).and("status").is(DataConstants.MODEL_DEPLOYED).and("_id").ne(exceptId));
        Update u = new Update().set("status", DataConstants.MODEL_RETIRED).set("updatedAt", now);
        return mongoTemplate.updateMulti(q, u, AiModelVersion.class).getModifiedCount();
    }
}
