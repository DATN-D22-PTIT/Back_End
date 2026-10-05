package com.weather.service1.scheduler;

import com.weather.service1.model.JobLock;
import com.weather.service1.repository.JobLockRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.Instant;

/**
 * Khóa job dùng chung giữa các instance service1 (collection job_locks, _id = job + mốc bắt đầu của lượt chạy).
 * Chỉ instance chèn được bản ghi đầu tiên mới chạy lượt đó, nên nhiều instance không gọi Open-Meteo trùng nhau.
 * Bản ghi tự xóa sau 2 ngày (TTL index do MongoIndexInitializer tạo).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JobLockManager {

    private static final String OWNER = ManagementFactory.getRuntimeMXBean().getName();

    private final JobLockRepository jobLockRepository;

    /** Mốc bắt đầu của lượt (khung {@code slot} tính từ epoch, vd. lượt 60 phút bắt đầu đầu giờ) chứa {@code now}. */
    public static Instant slotStart(Duration slot, Instant now) {
        long slotMillis = Math.max(1, slot.toMillis());
        return Instant.ofEpochMilli(Math.floorDiv(now.toEpochMilli(), slotMillis) * slotMillis);
    }

    /** true nếu instance này giành được lượt chạy job trong khung thời gian chứa {@code now}. */
    public boolean tryAcquire(String job, Duration slot, Instant now) {
        Instant slotStart = slotStart(slot, now);
        try {
            // insert (không phải save): trùng _id nghĩa là lượt này đã có instance khác giành.
            jobLockRepository.insert(JobLock.builder()
                    .id(job + ":" + slotStart)
                    .job(job)
                    .slotStart(slotStart)
                    .owner(OWNER)
                    // Thời điểm ghi thật (TTL tính theo createdAt), không phải now của lượt.
                    .createdAt(Instant.now())
                    .build());
            return true;
        } catch (DuplicateKeyException e) {
            log.info("Job {} (lượt {}) đã được instance khác chạy, bỏ qua", job, slotStart);
            return false;
        } catch (RuntimeException e) {
            log.warn("Không ghi được job_locks cho {}: {}. Vẫn chạy job.", job, e.getMessage());
            return true;
        }
    }
}
