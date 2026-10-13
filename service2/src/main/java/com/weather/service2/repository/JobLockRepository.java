package com.weather.service2.repository;

import com.weather.service2.model.JobLock;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Chỉ dùng insert (phát hiện trùng qua unique _id), không dùng save. */
public interface JobLockRepository extends MongoRepository<JobLock, String> {
}
