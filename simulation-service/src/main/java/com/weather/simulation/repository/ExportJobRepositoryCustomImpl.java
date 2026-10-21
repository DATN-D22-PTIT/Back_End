package com.weather.simulation.repository;

import com.weather.simulation.constant.DataConstants;
import com.weather.simulation.model.ExportJob;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class ExportJobRepositoryCustomImpl implements ExportJobRepositoryCustom {

    private static final List<String> ACTIVE = List.of(DataConstants.EXPORT_PENDING, DataConstants.EXPORT_RUNNING);

    private final MongoTemplate mongoTemplate;

    @Override
    public boolean markRunning(String id, Instant startedAt) {
        Query q = query(where("_id").is(id).and("status").is(DataConstants.EXPORT_PENDING));
        Update u = new Update().set("status", DataConstants.EXPORT_RUNNING).set("startedAt", startedAt);
        return mongoTemplate.updateFirst(q, u, ExportJob.class).getMatchedCount() > 0;
    }

    @Override
    public boolean markCompleted(String id, String filePath, String fileName, long fileSize, long rowCount,
                                 boolean truncated, Instant finishedAt, Instant expiresAt) {
        Query q = query(where("_id").is(id).and("status").is(DataConstants.EXPORT_RUNNING));
        Update u = new Update().set("status", DataConstants.EXPORT_COMPLETED)
                .set("resultFilePath", filePath)
                .set("fileName", fileName)
                .set("fileSize", fileSize)
                .set("rowCount", rowCount)
                .set("truncated", truncated)
                .set("finishedAt", finishedAt)
                .set("expiresAt", expiresAt);
        return mongoTemplate.updateFirst(q, u, ExportJob.class).getMatchedCount() > 0;
    }

    @Override
    public boolean markFailed(String id, String errorCode, String errorMessage, Instant finishedAt) {
        Query q = query(where("_id").is(id).and("status").in(ACTIVE));
        return mongoTemplate.updateFirst(q, failUpdate(errorCode, errorMessage, finishedAt), ExportJob.class)
                .getMatchedCount() > 0;
    }

    @Override
    public List<ExportJob> findExpired(Instant now) {
        return mongoTemplate.find(query(where("status").is(DataConstants.EXPORT_COMPLETED).and("expiresAt").lte(now)),
                ExportJob.class);
    }

    @Override
    public boolean markExpired(String id) {
        Query q = query(where("_id").is(id).and("status").is(DataConstants.EXPORT_COMPLETED));
        Update u = new Update().set("status", DataConstants.EXPORT_EXPIRED).set("resultFilePath", null);
        return mongoTemplate.updateFirst(q, u, ExportJob.class).getMatchedCount() > 0;
    }

    @Override
    public long failStale(Instant createdBefore, String errorCode, String errorMessage, Instant finishedAt) {
        Query q = query(where("status").in(ACTIVE).and("createdAt").lt(createdBefore));
        return mongoTemplate.updateMulti(q, failUpdate(errorCode, errorMessage, finishedAt), ExportJob.class)
                .getModifiedCount();
    }

    private static Update failUpdate(String errorCode, String errorMessage, Instant finishedAt) {
        return new Update().set("status", DataConstants.EXPORT_FAILED).set("errorCode", errorCode)
                .set("errorMessage", errorMessage).set("finishedAt", finishedAt);
    }
}
