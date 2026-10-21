package com.weather.simulation.model;

import com.weather.simulation.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;
import java.util.List;

/**
 * Yêu cầu xuất dữ liệu ra Excel (collection export_jobs, UC5.3). Vòng đời PENDING -> RUNNING -> COMPLETED / FAILED; file
 * COMPLETED quá app.exports.retention bị xóa và job chuyển EXPIRED. locale = ngôn ngữ (Accept-Language) lúc tạo yêu cầu,
 * dùng cho tiêu đề cột.
 */
@Document(collection = MongoCollections.EXPORT_JOBS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExportJob {

    @Id
    private String id;

    /** userId (hex) người yêu cầu. */
    private String requestedBy;

    /** Tên người yêu cầu (claim name của JWT lúc tạo; có thể null). */
    private String requestedByName;

    /** PENDING | RUNNING | COMPLETED | FAILED | EXPIRED. */
    private String status;

    /** XLSX. */
    private String format;

    /** OBSERVATIONS | INGESTIONS | SIMULATION_RESULTS. */
    private String dataset;

    private Filter filterCriteria;

    /** Ngôn ngữ tiêu đề cột (vd. vi, en). */
    private String locale;

    @Field(write = Field.Write.ALWAYS)
    private String resultFilePath;

    private String fileName;

    private Long fileSize;

    private Long rowCount;

    /** true nếu dữ liệu vượt app.exports.max-rows và bị cắt. */
    private Boolean truncated;

    private String errorCode;

    @Field(write = Field.Write.ALWAYS)
    private String errorMessage;

    private Instant createdAt;

    private Instant startedAt;

    @Field(write = Field.Write.ALWAYS)
    private Instant finishedAt;

    private Instant expiresAt;

    /** Điều kiện lọc của yêu cầu xuất. */
    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Filter {
        private String dataset;
        private List<String> regionCodes;
        private Instant from;
        private Instant to;
        private List<String> metrics;
        private String sessionId;
    }
}
