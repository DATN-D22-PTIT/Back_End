package com.weather.authen.repository;

import com.weather.authen.model.Role;
import com.weather.authen.model.User;
import com.weather.authen.model.UserRole;
import com.weather.authen.model.UserStatus;
import com.weather.authen.util.SearchUtils;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Collation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.springframework.data.mongodb.core.aggregation.Aggregation.count;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.facet;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.group;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.match;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.newAggregation;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.unwind;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class UserRepositoryCustomImpl implements UserRepositoryCustom {

    /** Số chữ số tối thiểu của q mới tìm theo SĐT (tránh "1" khớp mọi SĐT). */
    private static final int MIN_PHONE_DIGITS = 3;
    /** Sắp theo họ tên dùng collation tiếng Việt (Ă sau A, Đ sau D...). */
    private static final String VIETNAMESE_COLLATION = "vi";
    private static final String FIELD_ID = "_id";
    private static final String FIELD_FULL_NAME = "fullName";
    private static final String FIELD_STATUS = "status";
    private static final String FIELD_ROLE = "roles.role";
    private static final String FIELD_UPDATED_AT = "updatedAt";
    private static final String FACET_COUNT = "n";

    private final MongoTemplate mongoTemplate;

    @Override
    public void updateLastLoginAt(String userId, Instant at) {
        mongoTemplate.updateFirst(query(where(FIELD_ID).is(userId)),
                new Update().set("lastLoginAt", at), User.class);
    }

    @Override
    public Optional<User> updateProfile(String userId, String fullName, String phone, String organization,
                                        boolean resetPhoneVerified, Instant now) {
        Update update = new Update()
                .set(FIELD_FULL_NAME, fullName)
                .set("phone", phone)
                .set("organization", organization)
                .set(FIELD_UPDATED_AT, now);
        if (resetPhoneVerified) {
            update.set("phoneVerified", false);
        }
        return Optional.ofNullable(mongoTemplate.findAndModify(query(where(FIELD_ID).is(userId)), update,
                FindAndModifyOptions.options().returnNew(true), User.class));
    }

    @Override
    public void markPhoneVerifiedLogin(String userId, Instant now) {
        mongoTemplate.updateFirst(query(where(FIELD_ID).is(userId)),
                new Update().set("phoneVerified", true).set("lastLoginAt", now).set(FIELD_UPDATED_AT, now),
                User.class);
    }

    @Override
    public void recordSocialLogin(String userId, Instant now, String avatarUrl, boolean emailVerified) {
        Update update = new Update().set("lastLoginAt", now).set(FIELD_UPDATED_AT, now);
        if (avatarUrl != null) {
            update.set("avatarUrl", avatarUrl);
        }
        if (emailVerified) {
            update.set("emailVerified", true);
        }
        mongoTemplate.updateFirst(query(where(FIELD_ID).is(userId)), update, User.class);
    }

    @Override
    public Page<User> search(UserFilter filter, Pageable pageable) {
        Query query = new Query(filterCriteria(filter));
        long total = mongoTemplate.count(query, User.class);
        query.with(pageable);
        if (pageable.getSort().getOrderFor(FIELD_FULL_NAME) != null) {
            query.collation(Collation.of(VIETNAMESE_COLLATION));
        }
        List<User> items = total == 0 ? List.of() : mongoTemplate.find(query, User.class);
        return new PageImpl<>(items, pageable, total);
    }

    private static Criteria filterCriteria(UserFilter filter) {
        List<Criteria> all = new ArrayList<>();
        if (filter.role() != null) {
            all.add(where(FIELD_ROLE).is(filter.role().name()));
        }
        if (filter.status() != null) {
            all.add(where(FIELD_STATUS).is(filter.status().name()));
        }
        if (StringUtils.hasText(filter.q())) {
            String q = filter.q().trim();
            List<Criteria> any = new ArrayList<>();
            any.add(where(FIELD_FULL_NAME).regex(SearchUtils.accentInsensitiveRegex(q), "i"));
            any.add(where("email").regex(SearchUtils.literalRegex(q), "i"));
            String digits = SearchUtils.phoneDigits(q, MIN_PHONE_DIGITS);
            if (digits != null) {
                any.add(where("phone").regex(SearchUtils.literalRegex(digits)));
            }
            if (SearchUtils.looksLikeObjectId(q)) {
                any.add(where(FIELD_ID).is(q.toLowerCase()));
            }
            all.add(new Criteria().orOperator(any));
        }
        return all.isEmpty() ? new Criteria() : new Criteria().andOperator(all);
    }

    @Override
    public Optional<User> updateRoles(String userId, List<UserRole> roles, Instant now) {
        return Optional.ofNullable(mongoTemplate.findAndModify(query(where(FIELD_ID).is(userId)),
                new Update().set("roles", roles).set(FIELD_UPDATED_AT, now),
                FindAndModifyOptions.options().returnNew(true), User.class));
    }

    @Override
    public Optional<User> updateStatus(String userId, UserStatus status, String reason, String changedBy,
                                       Instant now) {
        Update update = new Update().set(FIELD_STATUS, status.name()).set(FIELD_UPDATED_AT, now);
        if (status == UserStatus.LOCKED) {
            update.set("lockedAt", now).set("lockedBy", changedBy);
            if (StringUtils.hasText(reason)) {
                update.set("lockReason", reason);
            } else {
                update.unset("lockReason");
            }
        } else {
            update.unset("lockReason").unset("lockedAt").unset("lockedBy");
        }
        return Optional.ofNullable(mongoTemplate.findAndModify(query(where(FIELD_ID).is(userId)), update,
                FindAndModifyOptions.options().returnNew(true), User.class));
    }

    @Override
    public long countActiveWithRole(Role role) {
        return mongoTemplate.count(query(where(FIELD_STATUS).is(UserStatus.ACTIVE.name())
                .and(FIELD_ROLE).is(role.name())), User.class);
    }

    @Override
    public boolean isActiveWithRole(String userId, Role role) {
        return mongoTemplate.exists(query(where(FIELD_ID).is(userId)
                .and(FIELD_STATUS).is(UserStatus.ACTIVE.name())
                .and(FIELD_ROLE).is(role.name())), User.class);
    }

    @Override
    public Map<String, Long> countByRole() {
        Aggregation aggregation = newAggregation(unwind("roles"), group(FIELD_ROLE).count().as(FACET_COUNT));
        return toCountMap(mongoTemplate.aggregate(aggregation, User.class, Document.class).getMappedResults());
    }

    @Override
    public UserStats stats(Instant createdSince, Instant activeSince) {
        Aggregation aggregation = newAggregation(facet(count().as(FACET_COUNT)).as("total")
                .and(unwind("roles"), group(FIELD_ROLE).count().as(FACET_COUNT)).as("byRole")
                .and(group(FIELD_STATUS).count().as(FACET_COUNT)).as("byStatus")
                .and(match(where("createdAt").gte(createdSince)), count().as(FACET_COUNT)).as("created")
                .and(match(where("lastLoginAt").gte(activeSince)), count().as(FACET_COUNT)).as("active"));
        Document row = mongoTemplate.aggregate(aggregation, User.class, Document.class).getUniqueMappedResult();
        if (row == null) {
            return new UserStats(0, Map.of(), Map.of(), 0, 0);
        }
        return new UserStats(
                singleCount(row.getList("total", Document.class)),
                toCountMap(row.getList("byRole", Document.class)),
                toCountMap(row.getList("byStatus", Document.class)),
                singleCount(row.getList("created", Document.class)),
                singleCount(row.getList("active", Document.class)));
    }

    /** Dòng { _id: giá trị, n: số lượng } -> map giá trị -> số lượng (bỏ _id null). */
    private static Map<String, Long> toCountMap(List<Document> rows) {
        Map<String, Long> result = new LinkedHashMap<>();
        if (rows != null) {
            for (Document d : rows) {
                Object key = d.get(FIELD_ID);
                if (key != null) {
                    result.put(key.toString(), ((Number) d.get(FACET_COUNT)).longValue());
                }
            }
        }
        return result;
    }

    /** Kết quả $count trong $facet: mảng rỗng (0 document) hoặc một dòng { n }. */
    private static long singleCount(List<Document> rows) {
        return rows == null || rows.isEmpty() ? 0 : ((Number) rows.get(0).get(FACET_COUNT)).longValue();
    }
}
