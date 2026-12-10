package com.weather.simulation.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Kịch bản trên một đợt thời tiết có thật (nhúng trong kịch bản và phiên). strength = độ mạnh của khối không khí phía Bắc so
 * với thực tế: 1 = như thật, 0 = không có khối khí này (trung bình nhiều năm), 1.5 = mạnh hơn 50%. Với strength = 1, kết quả
 * của phiên là bản model tự tái hiện đợt đó.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EventForcing {

    /** Mã đợt của ai-engine (GET /v1/events). */
    private String eventId;

    /** Loại đợt: COLD_SURGE. */
    private String type;

    private Double strength;
}
