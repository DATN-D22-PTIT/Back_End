package com.weather.service1.repository;

import com.weather.service1.constant.MongoCollections;
import com.weather.service1.model.AdministrativeBoundary;
import com.weather.service1.repository.support.BulkResult;
import com.weather.service1.repository.support.BulkWriteSupport;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class AdministrativeBoundaryRepositoryCustomImpl implements AdministrativeBoundaryRepositoryCustom {

    /** Trường khoảng cách (m) do $geoNear thêm vào kết quả của findNearest. */
    private static final String NEAREST_DISTANCE = "distanceMeters";

    private final MongoTemplate mongoTemplate;

    @Override
    public BulkResult upsertProvinces(List<AdministrativeBoundary> provinces) {
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, AdministrativeBoundary.class);
        List<String> ids = new ArrayList<>();
        for (AdministrativeBoundary b : provinces) {
            Update update = new Update()
                    .set("geometry", b.getGeometry())
                    .set("bbox", b.getBbox())
                    .set("centroid", b.getCentroid())
                    .set("level", b.getLevel())
                    .set("unitType", b.getUnitType())
                    .set("parentCode", b.getParentCode())
                    .set("fullName", b.getFullName())
                    .set("region", b.getRegion())
                    .set("effectiveFrom", b.getEffectiveFrom())
                    .set("source", b.getSource())
                    .set("sourceVersion", b.getSourceVersion())
                    .setOnInsert("name", b.getName())
                    .setOnInsert("searchName", b.getSearchName())
                    .setOnInsert("areaKm2", b.getAreaKm2())
                    .setOnInsert("population", b.getPopulation())
                    .setOnInsert("headquarters", b.getHeadquarters())
                    .setOnInsert("mergedFrom", b.getMergedFrom());
            ops.upsert(query(where("_id").is(b.getId())), update);
            ids.add(b.getId());
        }
        return BulkWriteSupport.execute(ops, ids);
    }

    @Override
    public BulkResult upsertCommunes(List<AdministrativeBoundary> communes) {
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, AdministrativeBoundary.class);
        List<String> ids = new ArrayList<>();
        for (AdministrativeBoundary b : communes) {
            Update update = new Update()
                    .set("name", b.getName())
                    .set("fullName", b.getFullName())
                    .set("searchName", b.getSearchName())
                    .set("level", b.getLevel())
                    .set("unitType", b.getUnitType())
                    .set("parentCode", b.getParentCode())
                    .set("geometry", b.getGeometry())
                    .set("centroid", b.getCentroid())
                    .set("areaKm2", b.getAreaKm2())
                    .set("mergedFrom", b.getMergedFrom())
                    .set("effectiveFrom", b.getEffectiveFrom())
                    .set("source", b.getSource())
                    .set("sourceVersion", b.getSourceVersion());
            if (b.getBbox() != null) {
                update.set("bbox", b.getBbox());
            }
            ops.upsert(query(where("_id").is(b.getId())), update);
            ids.add(b.getId());
        }
        return BulkWriteSupport.execute(ops, ids);
    }

    @Override
    public Optional<AdministrativeBoundary> findFirstIntersecting(String level, GeoJsonPoint point) {
        Query q = query(where("level").is(level).and("geometry").intersects(point)).limit(1);
        q.fields().include("_id", "parentCode");
        return Optional.ofNullable(mongoTemplate.findOne(q, AdministrativeBoundary.class));
    }

    @Override
    public Optional<NearestUnit> findNearest(String level, GeoJsonPoint point, double maxMeters) {
        // $geoNear viết tường minh: điểm GeoJSON -> maxDistance và distanceField đều tính bằng mét.
        Document geoNear = new Document("$geoNear", new Document()
                .append("near", new Document("type", "Point").append("coordinates", List.of(point.getX(), point.getY())))
                .append("key", "geometry")
                .append("distanceField", NEAREST_DISTANCE)
                .append("maxDistance", maxMeters)
                .append("spherical", true)
                .append("query", new Document("level", level)));
        AggregationOperation geoNearStage = context -> geoNear;
        Aggregation pipeline = Aggregation.newAggregation(
                geoNearStage,
                Aggregation.limit(1),
                Aggregation.project("parentCode", NEAREST_DISTANCE));
        // Theo tên collection (không theo kiểu): distanceMeters không phải thuộc tính của AdministrativeBoundary.
        Document row = mongoTemplate.aggregate(pipeline, MongoCollections.ADMINISTRATIVE_BOUNDARIES, Document.class)
                .getUniqueMappedResult();
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new NearestUnit(row.getString("_id"), row.getString("parentCode"),
                ((Number) row.get(NEAREST_DISTANCE)).doubleValue()));
    }
}
