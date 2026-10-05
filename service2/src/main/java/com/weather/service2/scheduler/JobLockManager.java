package com.weather.service2.scheduler;

import com.weather.service2.model.JobLock;
import com.weather.service2.repository.JobLockRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.Instant;

/**
 * Khóa job dùng chung giữa các instance (collection job_locks). Chỉ instance chèn được bản ghi đầu tiên mới chạy lượt đó.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JobLockManager {

    private static final String OWNER = ManagementFactory.getRuntimeMXBean().getName();

    private final JobLockRepository jobLockRepository;

    public boolean tryAcquire(String job, Duration slot, Instant now) {
        long slotMillis = Math.max(1, slot.toMillis());
        Instant slotStart = Instant.ofEpochMilli(now.toEpochMilli() / slotMillis * slotMillis);
        try {
            jobLockRepository.insert(JobLock.builder()
                    .id(job + ":" + slotStart)
                    .job(job)
                    .slotStart(slotStart)
                    .owner(OWNER)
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
