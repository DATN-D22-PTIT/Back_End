package com.weather.service1.repository;

import com.weather.service1.model.JobLock;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Truy cập job_locks. Chỉ dùng insert (trùng _id -> DuplicateKeyException: lượt đã có instance khác giành);
 * KHÔNG dùng save() vì save ghi đè khóa của instance khác.
 */
public interface JobLockRepository extends MongoRepository<JobLock, String> {
}
