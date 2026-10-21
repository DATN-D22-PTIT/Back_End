package com.weather.simulation.dto.response;

/** Giới hạn của kịch bản: số giờ tối đa, số ngày lùi / tới tối đa so với hiện tại, số tỉnh tối đa. */
public record SimulationLimitsResponse(int maxHours, int maxPastDays, int maxFutureDays, int maxRegions) {
}
