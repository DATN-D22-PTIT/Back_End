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
import java.util.Map;

/**
 * Phiên bản model AI (collection ai_model_versions, UC5.4; unique name + version). ai-engine nạp mọi bản DEPLOYED, đọc
 * artifactPath (thư mục chứa model.json). Mỗi purpose có tối đa một bản DEPLOYED (triển khai bản mới -> bản cũ RETIRED).
 */
@Document(collection = MongoCollections.AI_MODEL_VERSIONS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiModelVersion {

    @Id
    private String id;

    private String name;

    private String version;

    /** SIMULATION (hệ thống chỉ dùng model AI để mô phỏng). */
    private String purpose;

    /** DRAFT | TRAINING | TESTING | DEPLOYED | RETIRED. */
    private String status;

    @Field(write = Field.Write.ALWAYS)
    private String framework;

    @Field(write = Field.Write.ALWAYS)
    private String artifactPath;

    @Field(write = Field.Write.ALWAYS)
    private Map<String, Object> metrics;

    @Field(write = Field.Write.ALWAYS)
    private String changelog;

    @Field(write = Field.Write.ALWAYS)
    private Map<String, Object> trainingInfo;

    @Field(write = Field.Write.ALWAYS)
    private Instant deployedAt;

    @Field(write = Field.Write.ALWAYS)
    private String createdBy;

    private Instant createdAt;

    private Instant updatedAt;
}
