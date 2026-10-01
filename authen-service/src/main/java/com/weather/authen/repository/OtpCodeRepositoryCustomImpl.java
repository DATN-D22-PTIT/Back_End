package com.weather.authen.repository;

import com.weather.authen.model.OtpCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class OtpCodeRepositoryCustomImpl implements OtpCodeRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void consumeAllActive(String phone) {
        mongoTemplate.updateMulti(query(where("phone").is(phone).and("consumed").is(false)),
                new Update().set("consumed", true), OtpCode.class);
    }

    @Override
    public Optional<OtpCode> incrementAttempts(String otpId) {
        return Optional.ofNullable(mongoTemplate.findAndModify(
                query(where("_id").is(otpId).and("consumed").is(false)),
                new Update().inc("attempts", 1),
                FindAndModifyOptions.options().returnNew(true),
                OtpCode.class));
    }

    @Override
    public boolean consumeIfUsable(String otpId, int maxAttempts) {
        OtpCode consumed = mongoTemplate.findAndModify(
                query(where("_id").is(otpId).and("consumed").is(false)
                        .and("attempts").lt(maxAttempts)),
                new Update().set("consumed", true),
                OtpCode.class);
        return consumed != null;
    }

    @Override
    public void consume(String otpId) {
        mongoTemplate.updateFirst(new Query(where("_id").is(otpId)), new Update().set("consumed", true), OtpCode.class);
    }
}
