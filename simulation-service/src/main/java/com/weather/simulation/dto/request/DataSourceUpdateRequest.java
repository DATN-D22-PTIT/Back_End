package com.weather.simulation.dto.request;

import com.weather.simulation.constant.DataConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

/** Sửa nguồn dữ liệu (PUT /data/sources/{code}, ADMIN); thay toàn bộ các trường quản trị. */
public record DataSourceUpdateRequest(
        @NotBlank(message = "{data.source.name.required}")
        @Size(max = 200, message = "{data.source.name.required}")
        String name,
        @NotBlank(message = "{data.source.type.invalid}")
        @Pattern(regexp = DataConstants.SOURCE_TYPE_REGEX, message = "{data.source.type.invalid}")
        String type,
        @NotBlank(message = "{data.source.connectionMethod.invalid}")
        @Pattern(regexp = DataConstants.CONNECTION_METHOD_REGEX, message = "{data.source.connectionMethod.invalid}")
        String connectionMethod,
        @Size(max = 500, message = "{data.source.endpointUrl.tooLong}")
        String endpointUrl,
        @Size(max = 200, message = "{data.source.coverageArea.tooLong}")
        String coverageArea,
        Map<String, Object> config) {
}
