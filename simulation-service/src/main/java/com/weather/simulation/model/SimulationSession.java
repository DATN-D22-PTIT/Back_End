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
import java.util.Map;

/**
 * Một lần chạy mô phỏng (collection simulation_sessions, UC3.4). Lưu ảnh chụp kịch bản lúc chạy (tên, tỉnh, khoảng thời
 * gian, tham số) để kết quả ổn định dù kịch bản bị sửa sau đó; thông tin model chép lúc chạy. evaluation = tóm tắt lần
 * đánh giá gần nhất (UC3.5), chi tiết từng giờ nằm ở simulation_evaluations.
 */
@Document(collection = MongoCollections.SIMULATION_SESSIONS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimulationSession {

    @Id
    private String id;

    private String scenarioId;

    private String scenarioName;

    /** userId (hex) người chạy. */
    private String runBy;

    private String modelVersionId;

    private String modelName;

    private String modelVersion;

    /** QUEUED | RUNNING | COMPLETED | FAILED | CANCELLED. */
    private String status;

    /** 0-100. */
    private Integer progress;

    private Integer forecastHours;

    @Field(write = Field.Write.ALWAYS)
    private String note;

    private List<String> regionCodes;

    private Instant periodStart;

    private Instant periodEnd;

    private Map<String, Double> adjustedParams;

    /** SHOCK | SUSTAINED (chép từ kịch bản lúc chạy); null ở phiên cũ = SHOCK. */
    private String mode;

    /** Đợt thời tiết có thật của kịch bản; null = kịch bản tự đặt thông số. */
    private EventForcing event;

    private List<AreaAdjustment> areaAdjustments;

    /** Khóa i18n của lỗi (FAILED). */
    private String errorCode;

    /** Chi tiết lỗi kỹ thuật (FAILED). */
    @Field(write = Field.Write.ALWAYS)
    private String errorMessage;

    private Instant createdAt;

    private Instant startedAt;

    private Instant finishedAt;

    private EvaluationSummary evaluation;

    /** Tham số riêng cho một nhóm tỉnh (vùng tự vẽ). */
    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AreaAdjustment {
        private String name;
        private List<String> regionCodes;
        private Map<String, Double> params;
    }
}
