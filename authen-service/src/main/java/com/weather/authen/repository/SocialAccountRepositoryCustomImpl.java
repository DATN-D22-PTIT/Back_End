package com.weather.authen.repository;

import com.weather.authen.model.SocialAccount;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class SocialAccountRepositoryCustomImpl implements SocialAccountRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void recordLogin(String accountId, String userId, Instant now) {
        mongoTemplate.updateFirst(query(where("_id").is(accountId)),
                new Update().set("lastLoginAt", now).set("userId", userId), SocialAccount.class);
    }
}
