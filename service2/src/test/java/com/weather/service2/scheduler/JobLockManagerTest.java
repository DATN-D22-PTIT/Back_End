package com.weather.service2.scheduler;

import com.weather.service2.model.JobLock;
import com.weather.service2.repository.JobLockRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JobLockManagerTest {

    private final JobLockRepository repository = mock(JobLockRepository.class);
    private final JobLockManager manager = new JobLockManager(repository);
    private final Instant now = Instant.parse("2026-10-05T00:00:00Z");

    @Test
    void lan_dau_gianh_duoc_lan_sau_bi_tu_choi() {
        when(repository.insert(any(JobLock.class))).thenReturn(null);
        assertThat(manager.tryAcquire("job", Duration.ofMinutes(60), now)).isTrue();

        when(repository.insert(any(JobLock.class))).thenThrow(new DuplicateKeyException("dup"));
        assertThat(manager.tryAcquire("job", Duration.ofMinutes(60), now)).isFalse();
    }

    @Test
    void loi_khac_van_chay_job() {
        when(repository.insert(any(JobLock.class))).thenThrow(new DataAccessResourceFailureException("db down"));
        assertThat(manager.tryAcquire("job", Duration.ofMinutes(60), now)).isTrue();
    }
}
