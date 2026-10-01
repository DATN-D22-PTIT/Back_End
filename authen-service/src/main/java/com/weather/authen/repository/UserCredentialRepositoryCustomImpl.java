package com.weather.authen.repository;

import com.weather.authen.model.UserCredential;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class UserCredentialRepositoryCustomImpl implements UserCredentialRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public boolean updatePasswordHashIfMatches(String userId, String expectedHash, String newHash, Instant now) {
        var result = mongoTemplate.updateFirst(
                query(where("_id").is(userId).and("passwordHash").is(expectedHash)),
                new Update().set("passwordHash", newHash).set("updatedAt", now),
                UserCredential.class);
        return result.getMatchedCount() > 0;
    }
}
