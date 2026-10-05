package com.weather.service1.dto.response;

import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.AdvisoryType;

/**
 * Một cảnh báo đang hiệu lực của một tỉnh (dùng chung cho GET /api/v1/map/advisories và /advisories/{regionCode}).
 * type / level là mã cố định; from / to (ISO-8601 +07:00) là khoảng [from, to); peakValue theo unit (°C, mm, km/h, %, m);
 * title đã dịch theo Accept-Language.
 */
public record AdvisoryItemResponse(String regionCode, String regionName, AdvisoryType type, AdvisoryLevel level,
                                   String from, String to, double peakValue, String unit, String title) {
}
