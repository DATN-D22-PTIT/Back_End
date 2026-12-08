package com.weather.simulation.dto.request;

import com.weather.simulation.constant.SimulationStatuses;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Tạo / sửa kịch bản mô phỏng (POST / PUT /simulation/scenarios). adjustedParams: khóa tham số (GET /simulation/params) ->
 * giá trị; khoảng giá trị và giới hạn thời gian kiểm tra ở service. mode: SHOCK (mặc định) | SUSTAINED.
 */
public record ScenarioRequest(
        @NotBlank(message = "{simulation.name.required}")
        @Size(max = 200, message = "{simulation.name.tooLong}")
        String name,
        @Size(max = 2000, message = "{simulation.description.tooLong}")
        String description,
        @NotNull(message = "{simulation.area.required}")
        @Valid
        Area area,
        @NotNull(message = "{simulation.period.required}")
        @Valid
        Period period,
        Map<String, Double> adjustedParams,
        @Pattern(regexp = SimulationStatuses.MODE_SHOCK + "|" + SimulationStatuses.MODE_SUSTAINED,
                message = "{simulation.mode.invalid}")
        String mode) {

    /** Vùng áp dụng: PROVINCE (regionCode), ZONE (zoneCode), CUSTOM (customAreas). */
    public record Area(
            @NotBlank(message = "{simulation.area.type.invalid}")
            @Pattern(regexp = SimulationStatuses.AREA_PROVINCE + "|" + SimulationStatuses.AREA_ZONE + "|"
                    + SimulationStatuses.AREA_CUSTOM, message = "{simulation.area.type.invalid}")
            String type,
            String regionCode,
            String zoneCode,
            @Valid
            List<CustomArea> customAreas) {
    }

    /** Vùng tự vẽ: polygon GeoJSON (type Polygon), tham số riêng (ghi đè tham số chung cho các tỉnh giao vùng). */
    public record CustomArea(
            @Size(max = 100, message = "{simulation.area.name.tooLong}")
            String name,
            @NotNull(message = "{simulation.area.polygon.invalid}")
            Map<String, Object> polygon,
            Map<String, Double> adjustedParams) {
    }

    /** Khoảng mô phỏng: start (ISO-8601, làm tròn xuống đầu giờ) + số giờ. */
    public record Period(
            @NotNull(message = "{simulation.period.start.required}")
            Instant start,
            @NotNull(message = "{simulation.period.hours.required}")
            @Min(value = 1, message = "{simulation.period.hours.required}")
            @Max(value = 10_000, message = "{simulation.period.hours.required}")
            Integer hours) {
    }
}
