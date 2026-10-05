package com.weather.service2.model;

import com.weather.service2.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;

/**
 * Khóa một lượt chạy job (collection job_locks, dùng chung với service1). Tính duy nhất của _id chính là khóa:
 * chỉ instance chèn được bản ghi đầu tiên mới chạy lượt đó. TTL ttl_job_locks (2 ngày theo createdAt).
 */
@Document(collection = MongoCollections.JOB_LOCKS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JobLock {

    /** job + ":" + mốc bắt đầu lượt. */
    @MongoId(FieldType.STRING)
    private String id;

    private String job;

    private Instant slotStart;

    /** Instance đã giành lượt (pid@host). */
    private String owner;

    private Instant createdAt;
}
