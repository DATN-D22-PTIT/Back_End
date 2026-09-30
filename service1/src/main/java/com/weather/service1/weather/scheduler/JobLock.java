package com.weather.service1.weather.scheduler;

import com.mongodb.ErrorCategory;
import com.mongodb.MongoWriteException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

/**
 * Khóa job dùng chung giữa các instance service1 (collection job_locks, _id = job + mốc bắt đầu của lượt chạy).
 * Chỉ instance chèn được bản ghi đầu tiên mới chạy lượt đó, nên nhiều instance không gọi Open-Meteo trùng nhau.
 * Bản ghi tự xóa sau 2 ngày (TTL index do GeoSeeder tạo).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JobLock {

    public static final String COLLECTION = "job_locks";
    private static final String OWNER = ManagementFactory.getRuntimeMXBean().getName();

    private final MongoTemplate mongo;

    /** true nếu instance này giành được lượt chạy job trong khung thời gian chứa {@code now}. */
    public boolean tryAcquire(String job, Duration slot, Instant now) {
        long slotMillis = Math.max(1, slot.toMillis());
        Instant slotStart = Instant.ofEpochMilli(now.toEpochMilli() / slotMillis * slotMillis);
        String id = job + ":" + slotStart;
        try {
            mongo.getCollection(COLLECTION).insertOne(new Document("_id", id)
                    .append("job", job)
                    .append("slotStart", Date.from(slotStart))
                    .append("owner", OWNER)
                    .append("createdAt", new Date()));
            return true;
        } catch (MongoWriteException e) {
            if (e.getError().getCategory() == ErrorCategory.DUPLICATE_KEY) {
                log.info("Job {} (lượt {}) đã được instance khác chạy, bỏ qua", job, slotStart);
                return false;
            }
            log.warn("Không ghi được job_locks cho {}: {}. Vẫn chạy job.", job, e.getMessage());
            return true;
        } catch (RuntimeException e) {
            log.warn("Không ghi được job_locks cho {}: {}. Vẫn chạy job.", job, e.getMessage());
            return true;
        }
    }
}
