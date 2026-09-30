package com.weather.service1.weather.scheduler;

import com.weather.service1.boundary.GeoSeeder;
import com.weather.service1.support.AbstractIntegrationTest;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class JobLockTest extends AbstractIntegrationTest {

    @Autowired
    JobLock lock;

    @Autowired
    GeoSeeder seeder;

    @Test
    void onlyOneInstanceWinsEachSlot() {
        Instant t = Instant.parse("2026-01-01T03:16:00Z");
        Duration slot = Duration.ofMinutes(15);
        assertThat(lock.tryAcquire("TEST_JOB", slot, t)).isTrue();
        // Instance khác (hoặc lần gọi thứ hai) trong cùng lượt 03:15-03:30 bị từ chối.
        assertThat(lock.tryAcquire("TEST_JOB", slot, t.plusSeconds(600))).isFalse();
        // Lượt kế tiếp được chạy.
        assertThat(lock.tryAcquire("TEST_JOB", slot, t.plus(slot))).isTrue();
        assertThat(mongo.getCollection(JobLock.COLLECTION).countDocuments(new Document("job", "TEST_JOB"))).isEqualTo(2);
    }

    @Test
    void seedingFinishesBeforeTraffic() {
        assertThat(seeder.isReady()).isTrue();
        boolean ttl = false;
        for (Document idx : mongo.getCollection(JobLock.COLLECTION).listIndexes()) {
            ttl |= "ttl_job_locks".equals(idx.getString("name"));
        }
        assertThat(ttl).isTrue();
    }
}
