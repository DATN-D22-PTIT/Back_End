package com.weather.simulation.dto.request;

import com.weather.simulation.constant.DataConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * Đăng ký / sửa phiên bản model AI (POST /data/models -> DRAFT, PUT /data/models/{id}; ADMIN). artifactPath = thư mục chứa
 * model.json trên máy chạy ai-engine.
 */
public record ModelRequest(
        @NotBlank(message = "{data.model.name.required}")
        @Size(max = 100, message = "{data.model.name.required}")
        String name,
        @NotBlank(message = "{data.model.version.required}")
        @Size(max = 50, message = "{data.model.version.required}")
        String version,
        @NotBlank(message = "{data.model.purpose.invalid}")
        @Pattern(regexp = DataConstants.MODEL_PURPOSE_REGEX, message = "{data.model.purpose.invalid}")
        String purpose,
        @Size(max = 100, message = "{data.model.framework.tooLong}")
        String framework,
        @NotBlank(message = "{data.model.artifact_required}")
        @Size(max = 500, message = "{data.model.artifact_required}")
        String artifactPath,
        Map<String, Object> metrics,
        @Size(max = 5000, message = "{data.model.changelog.tooLong}")
        String changelog,
        Map<String, Object> trainingInfo) {
}
