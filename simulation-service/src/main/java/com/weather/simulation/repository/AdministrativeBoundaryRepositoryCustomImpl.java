package com.weather.simulation.repository;

import com.mongodb.MongoException;
import com.weather.simulation.constant.MongoCollections;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RequiredArgsConstructor
public class AdministrativeBoundaryRepositoryCustomImpl implements AdministrativeBoundaryRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public List<String> findIntersectingCodes(String level, Map<String, Object> geometry) {
        Document filter = new Document("level", level)
                .append("geometry", new Document("$geoIntersects", new Document("$geometry", new Document(geometry))));
        List<String> codes = new ArrayList<>();
        try {
            mongoTemplate.getCollection(MongoCollections.ADMINISTRATIVE_BOUNDARIES)
                    .find(filter)
                    .projection(new Document("_id", 1))
                    .sort(new Document("_id", 1))
                    .forEach(d -> codes.add(String.valueOf(d.get("_id"))));
        } catch (MongoException | DataAccessException e) {
            // MongoDB từ chối hình (vòng không khép, tự cắt, tọa độ sai...).
            throw new IllegalArgumentException(e.getMessage(), e);
        }
        return codes;
    }
}
