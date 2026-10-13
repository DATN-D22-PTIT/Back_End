package com.weather.authen.repository;

import com.weather.authen.model.RefreshToken;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class RefreshTokenRepositoryCustomImpl implements RefreshTokenRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public Optional<RefreshToken> rotate(String tokenHash, Instant now) {
        return Optional.ofNullable(mongoTemplate.findAndModify(
                query(where("tokenHash").is(tokenHash).and("revoked").is(false).and("expiresAt").gt(now)),
                new Update().set("revoked", true).set("rotatedAt", now),
                FindAndModifyOptions.options().returnNew(true),
                RefreshToken.class));
    }

    @Override
    public Optional<RefreshToken> revokeByTokenHash(String tokenHash) {
        return Optional.ofNullable(mongoTemplate.findAndModify(
                query(where("tokenHash").is(tokenHash)),
                new Update().set("revoked", true),
                RefreshToken.class));
    }

    @Override
    public void revokeAllActive(String userId) {
        mongoTemplate.updateMulti(
                query(where("userId").is(userId).and("revoked").is(false)),
                new Update().set("revoked", true),
                RefreshToken.class);
    }
}
