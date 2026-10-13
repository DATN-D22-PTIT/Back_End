package com.weather.service2.dto.response;

/**
 * Trạng thái thời tiết đã chuẩn hóa: code nhóm (CLEAR/RAIN/...), description dịch theo Accept-Language, icon nhóm.
 */
public record ConditionRef(String code, String description, String icon) {
}
