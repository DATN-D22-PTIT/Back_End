package com.weather.authen.repository;

import com.weather.authen.model.UserCredential;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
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

    @Override
    public boolean recordFailedLogin(String userId, int maxAttempts, Instant lockUntil) {
        UserCredential after = mongoTemplate.findAndModify(query(where("_id").is(userId)),
                new Update().inc("failedAttempts", 1), FindAndModifyOptions.options().returnNew(true),
                UserCredential.class);
        if (after == null || after.getFailedAttempts() == null || after.getFailedAttempts() < maxAttempts) {
            return false;
        }
        mongoTemplate.updateFirst(query(where("_id").is(userId)),
                new Update().set("failedAttempts", 0).set("lockedUntil", lockUntil), UserCredential.class);
        return true;
    }

    @Override
    public void clearFailedLogins(String userId) {
        mongoTemplate.updateFirst(query(where("_id").is(userId).orOperator(where("failedAttempts").gt(0),
                        where("lockedUntil").ne(null))),
                new Update().unset("failedAttempts").unset("lockedUntil"), UserCredential.class);
    }
}
