package com.weather.simulation.config;

import com.mongodb.MongoCommandException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.IndexOptions;
import com.weather.simulation.constant.MongoCollections;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Index của các collection simulation-service sở hữu (idempotent; {@code auto-index-creation=false}). Tên index phải khớp
 * database/mongodb/02_init_weather_db.js. Collection chỉ đọc (administrative_boundaries, hourly_forecasts, forecast_archive,
 * observed_weather_history, raw_weather_ingestions, weather_data_sources) do service ghi / script tạo index.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MongoIndexInitializer implements SmartInitializingSingleton {

    private final MongoTemplate mongoTemplate;

    @Override
    public void afterSingletonsInstantiated() {
        ensureIndexes();
    }

    public void ensureIndexes() {
        ensureIndex(MongoCollections.METEOROLOGICAL_ZONES, new Document("regionCodes", 1),
                new IndexOptions().name("ix_zones_regions"));

        ensureIndex(MongoCollections.SIMULATION_SCENARIOS, new Document("createdBy", 1).append("createdAt", -1),
                new IndexOptions().name("ix_scenarios_owner"));
        ensureIndex(MongoCollections.SIMULATION_SCENARIOS, new Document("customAreas.polygon", "2dsphere"),
                new IndexOptions().name("geo_scenarios_areas"));

        ensureIndex(MongoCollections.SIMULATION_SESSIONS, new Document("scenarioId", 1).append("createdAt", -1),
                new IndexOptions().name("ix_sessions_scenario"));
        ensureIndex(MongoCollections.SIMULATION_SESSIONS, new Document("runBy", 1).append("createdAt", -1),
                new IndexOptions().name("ix_sessions_runby"));
        ensureIndex(MongoCollections.SIMULATION_SESSIONS, new Document("status", 1).append("createdAt", 1),
                new IndexOptions().name("ix_sessions_status"));
        ensureIndex(MongoCollections.SIMULATION_SESSIONS, new Document("modelVersionId", 1),
                new IndexOptions().name("ix_sessions_model"));

        ensureIndex(MongoCollections.SIMULATION_RESULTS,
                new Document("sessionId", 1).append("forecastHour", 1).append("regionCode", 1),
                new IndexOptions().name("ux_sim_results").unique(true));
        ensureIndex(MongoCollections.SIMULATION_RESULTS,
                new Document("sessionId", 1).append("regionCode", 1).append("forecastHour", 1),
                new IndexOptions().name("ix_sim_results_region"));

        ensureIndex(MongoCollections.SIMULATION_EVALUATIONS,
                new Document("sessionId", 1).append("regionCode", 1).append("evalTime", 1).append("metricType", 1),
                new IndexOptions().name("ux_sim_eval").unique(true));

        ensureIndex(MongoCollections.EXPORT_JOBS, new Document("requestedBy", 1).append("createdAt", -1),
                new IndexOptions().name("ix_export_owner"));
        ensureIndex(MongoCollections.EXPORT_JOBS, new Document("status", 1).append("expiresAt", 1),
                new IndexOptions().name("ix_export_status_expires"));

        ensureIndex(MongoCollections.AI_MODEL_VERSIONS, new Document("name", 1).append("version", 1),
                new IndexOptions().name("ux_models_name_version").unique(true));
        ensureIndex(MongoCollections.AI_MODEL_VERSIONS, new Document("purpose", 1).append("status", 1),
                new IndexOptions().name("ix_models_purpose_status"));
    }

    /** Tạo index nếu chưa có index cùng tên; index trùng key khác tên hoặc khác option chỉ ghi cảnh báo. */
    private void ensureIndex(String collection, Document keys, IndexOptions options) {
        MongoCollection<Document> coll = mongoTemplate.getCollection(collection);
        try {
            for (Document idx : coll.listIndexes()) {
                if (options.getName().equals(idx.getString("name"))) {
                    return;
                }
            }
            coll.createIndex(keys, options);
            log.info("Đã tạo index {}.{}", collection, options.getName());
        } catch (MongoCommandException e) {
            if (e.getErrorCode() == 85 || e.getErrorCode() == 86) {
                log.warn("Index {}.{} trùng định nghĩa đã có, giữ nguyên: {}", collection, options.getName(), e.getErrorMessage());
            } else {
                throw e;
            }
        }
    }
}
