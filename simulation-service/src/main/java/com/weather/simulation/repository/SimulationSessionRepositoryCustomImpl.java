package com.weather.simulation.repository;

import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.model.EvaluationSummary;
import com.weather.simulation.model.SimulationSession;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class SimulationSessionRepositoryCustomImpl implements SimulationSessionRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public Page<SimulationSession> search(String runBy, String scenarioId, String status, Pageable pageable) {
        Criteria c = new Criteria();
        if (runBy != null) {
            c = c.and("runBy").is(runBy);
        }
        if (scenarioId != null) {
            c = c.and("scenarioId").is(scenarioId);
        }
        if (status != null) {
            c = c.and("status").is(status);
        }
        Query q = query(c);
        long total = mongoTemplate.count(q, SimulationSession.class);
        q.with(Sort.by(Sort.Direction.DESC, "createdAt")).skip(pageable.getOffset()).limit(pageable.getPageSize());
        List<SimulationSession> items = mongoTemplate.find(q, SimulationSession.class);
        return new PageImpl<>(items, pageable, total);
    }

    @Override
    public boolean markRunning(String id, int progress, Instant startedAt) {
        Query q = query(where("_id").is(id).and("status").is(SimulationStatuses.SESSION_QUEUED));
        Update u = new Update().set("status", SimulationStatuses.SESSION_RUNNING).set("progress", progress)
                .set("startedAt", startedAt);
        return mongoTemplate.updateFirst(q, u, SimulationSession.class).getMatchedCount() > 0;
    }

    @Override
    public boolean updateProgress(String id, int progress) {
        Query q = query(where("_id").is(id).and("status").is(SimulationStatuses.SESSION_RUNNING));
        return mongoTemplate.updateFirst(q, new Update().set("progress", progress), SimulationSession.class)
                .getMatchedCount() > 0;
    }

    @Override
    public boolean markCompleted(String id, Instant finishedAt) {
        Query q = query(where("_id").is(id).and("status").is(SimulationStatuses.SESSION_RUNNING));
        Update u = new Update().set("status", SimulationStatuses.SESSION_COMPLETED)
                .set("progress", SimulationStatuses.PROGRESS_DONE).set("finishedAt", finishedAt);
        return mongoTemplate.updateFirst(q, u, SimulationSession.class).getMatchedCount() > 0;
    }

    @Override
    public boolean markFailed(String id, String errorCode, String errorMessage, Instant finishedAt) {
        Query q = query(where("_id").is(id).and("status").in(SimulationStatuses.SESSION_ACTIVE));
        return mongoTemplate.updateFirst(q, failUpdate(errorCode, errorMessage, finishedAt), SimulationSession.class)
                .getMatchedCount() > 0;
    }

    @Override
    public long failStale(Instant createdBefore, String errorCode, String errorMessage, Instant finishedAt) {
        Query q = query(where("status").in(SimulationStatuses.SESSION_ACTIVE).and("createdAt").lt(createdBefore));
        return mongoTemplate.updateMulti(q, failUpdate(errorCode, errorMessage, finishedAt), SimulationSession.class)
                .getModifiedCount();
    }

    @Override
    public boolean updateNote(String id, String note) {
        return mongoTemplate.updateFirst(query(where("_id").is(id)), new Update().set("note", note), SimulationSession.class)
                .getMatchedCount() > 0;
    }

    @Override
    public boolean saveEvaluation(String id, EvaluationSummary evaluation) {
        return mongoTemplate.updateFirst(query(where("_id").is(id)), new Update().set("evaluation", evaluation),
                SimulationSession.class).getMatchedCount() > 0;
    }

    @Override
    public long deleteByIds(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return mongoTemplate.remove(query(where("_id").in(ids)), SimulationSession.class).getDeletedCount();
    }

    private static Update failUpdate(String errorCode, String errorMessage, Instant finishedAt) {
        return new Update().set("status", SimulationStatuses.SESSION_FAILED).set("errorCode", errorCode)
                .set("errorMessage", errorMessage).set("finishedAt", finishedAt);
    }
}
