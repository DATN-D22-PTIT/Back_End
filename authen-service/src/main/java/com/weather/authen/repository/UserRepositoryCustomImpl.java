package com.weather.authen.repository;

import com.weather.authen.model.User;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class UserRepositoryCustomImpl implements UserRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void updateLastLoginAt(String userId, Instant at) {
        mongoTemplate.updateFirst(query(where("_id").is(userId)),
                new Update().set("lastLoginAt", at), User.class);
    }

    @Override
    public Optional<User> updateProfile(String userId, String fullName, String phone, String organization,
                                        boolean resetPhoneVerified, Instant now) {
        Update update = new Update()
                .set("fullName", fullName)
                .set("phone", phone)
                .set("organization", organization)
                .set("updatedAt", now);
        if (resetPhoneVerified) {
            update.set("phoneVerified", false);
        }
        return Optional.ofNullable(mongoTemplate.findAndModify(query(where("_id").is(userId)), update,
                FindAndModifyOptions.options().returnNew(true), User.class));
    }

    @Override
    public void markPhoneVerifiedLogin(String userId, Instant now) {
        mongoTemplate.updateFirst(query(where("_id").is(userId)),
                new Update().set("phoneVerified", true).set("lastLoginAt", now).set("updatedAt", now),
                User.class);
    }

    @Override
    public void recordSocialLogin(String userId, Instant now, String avatarUrl, boolean emailVerified) {
        Update update = new Update().set("lastLoginAt", now).set("updatedAt", now);
        if (avatarUrl != null) {
            update.set("avatarUrl", avatarUrl);
        }
        if (emailVerified) {
            update.set("emailVerified", true);
        }
        mongoTemplate.updateFirst(query(where("_id").is(userId)), update, User.class);
    }
}
