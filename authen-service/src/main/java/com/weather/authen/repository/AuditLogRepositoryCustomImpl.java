package com.weather.authen.repository;

import com.weather.authen.model.AuditLog;
import com.weather.authen.util.SearchUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;

@RequiredArgsConstructor
public class AuditLogRepositoryCustomImpl implements AuditLogRepositoryCustom {

    private static final String FIELD_CREATED_AT = "createdAt";

    private final MongoTemplate mongoTemplate;

    @Override
    public Page<AuditLog> search(AuditLogFilter filter, Pageable pageable) {
        Query query = new Query(filterCriteria(filter));
        long total = mongoTemplate.count(query, AuditLog.class);
        // Luôn mới nhất trước, _id giảm dần để phân trang ổn định khi trùng thời điểm.
        query.with(PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, FIELD_CREATED_AT, "_id")));
        List<AuditLog> items = total == 0 ? List.of() : mongoTemplate.find(query, AuditLog.class);
        return new PageImpl<>(items, pageable, total);
    }

    private static Criteria filterCriteria(AuditLogFilter filter) {
        List<Criteria> all = new ArrayList<>();
        if (filter.action() != null) {
            all.add(where("action").is(filter.action().name()));
        }
        if (filter.result() != null) {
            all.add(where("result").is(filter.result().name()));
        }
        if (StringUtils.hasText(filter.userId())) {
            all.add(where("userId").is(filter.userId().trim()));
        }
        if (filter.from() != null || filter.to() != null) {
            Criteria time = where(FIELD_CREATED_AT);
            if (filter.from() != null) {
                time.gte(filter.from());
            }
            if (filter.to() != null) {
                time.lte(filter.to());
            }
            all.add(time);
        }
        if (StringUtils.hasText(filter.q())) {
            String q = filter.q().trim();
            String name = SearchUtils.accentInsensitiveRegex(q);
            all.add(new Criteria().orOperator(
                    where("userName").regex(name, "i"),
                    where("targetName").regex(name, "i"),
                    where("ipAddress").regex("^" + SearchUtils.literalRegex(q)),
                    where("targetId").is(q)));
        }
        return all.isEmpty() ? new Criteria() : new Criteria().andOperator(all);
    }
}
