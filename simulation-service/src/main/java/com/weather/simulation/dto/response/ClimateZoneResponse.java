package com.weather.simulation.dto.response;

import java.util.List;

/** Vùng khí hậu (UC3.2) và mã các tỉnh thành viên. */
public record ClimateZoneResponse(String code, String name, String description, List<String> regionCodes) {
}
