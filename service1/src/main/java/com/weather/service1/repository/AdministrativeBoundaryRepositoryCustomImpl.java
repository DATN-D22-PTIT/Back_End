package com.weather.service1.repository;

import com.weather.service1.model.AdministrativeBoundary;
import com.weather.service1.repository.support.BulkResult;
import com.weather.service1.repository.support.BulkWriteSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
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
    public Optional<AdministrativeBoundary> findNearest(String level, GeoJsonPoint point, double maxMeters) {
        Query q = query(where("level").is(level).and("geometry").near(point).maxDistance(maxMeters)).limit(1);
        q.fields().include("_id", "parentCode");
        return Optional.ofNullable(mongoTemplate.findOne(q, AdministrativeBoundary.class));
    }
}
