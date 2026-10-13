package com.weather.service2.model;

/**
 * Tuần trăng của một ngày địa phương (util/AstronomyUtils). Bốn pha chính (NEW, FIRST_QUARTER, FULL, LAST_QUARTER) chỉ gán
 * cho ngày chứa đúng thời điểm của pha; các ngày khác là pha trung gian. Lưu / trả dạng tên enum.
 */
public enum MoonPhase {
    NEW, WAXING_CRESCENT, FIRST_QUARTER, WAXING_GIBBOUS, FULL, WANING_GIBBOUS, LAST_QUARTER, WANING_CRESCENT
}
