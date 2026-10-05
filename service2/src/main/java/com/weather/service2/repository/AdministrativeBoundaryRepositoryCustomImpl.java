package com.weather.service2.repository;

import com.weather.service2.model.AdministrativeBoundary;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.data.mongodb.core.query.Query;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class AdministrativeBoundaryRepositoryCustomImpl implements AdministrativeBoundaryRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public Optional<AdministrativeBoundary> findFirstIntersecting(String level, GeoJsonPoint point) {
        Query q = query(where("level").is(level).and("geometry").intersects(point)).limit(1);
        q.fields().exclude("geometry");
        return Optional.ofNullable(mongoTemplate.findOne(q, AdministrativeBoundary.class));
    }

    @Override
    public Optional<AdministrativeBoundary> findNearest(String level, GeoJsonPoint point, double maxMeters) {
        Query q = query(where("level").is(level).and("geometry").near(point).maxDistance(maxMeters)).limit(1);
        q.fields().exclude("geometry");
        return Optional.ofNullable(mongoTemplate.findOne(q, AdministrativeBoundary.class));
    }

    @Override
    public List<AdministrativeBoundary> search(String normalized, int limit) {
        Map<String, AdministrativeBoundary> found = new LinkedHashMap<>();
        // Khớp tiền tố trước (dùng được index ix_boundaries_search), rồi bù bằng khớp chứa.
        collect(query(where("searchName").regex("^" + Pattern.quote(normalized))).limit(limit), found);
        if (found.size() < limit) {
            collect(query(where("searchName").regex(Pattern.quote(normalized))).limit(limit * 2), found);
        }
        List<AdministrativeBoundary> out = new ArrayList<>(found.values());
        out.sort(Comparator
                .comparingInt((AdministrativeBoundary b) -> prefixRank(b, normalized))
                .thenComparingInt(AdministrativeBoundaryRepositoryCustomImpl::levelRank)
                .thenComparing(b -> b.getName() == null ? "" : b.getName()));
        return out.size() > limit ? out.subList(0, limit) : out;
    }

    private void collect(Query q, Map<String, AdministrativeBoundary> found) {
        q.fields().exclude("geometry");
        for (AdministrativeBoundary b : mongoTemplate.find(q, AdministrativeBoundary.class)) {
            found.putIfAbsent(b.getId(), b);
        }
    }

    private static int prefixRank(AdministrativeBoundary b, String normalized) {
        String name = b.getSearchName() == null ? "" : b.getSearchName();
        return name.startsWith(normalized) ? 0 : 1;
    }

    private static int levelRank(AdministrativeBoundary b) {
        return AdministrativeBoundary.LEVEL_PROVINCE.equals(b.getLevel()) ? 0 : 1;
    }
}
