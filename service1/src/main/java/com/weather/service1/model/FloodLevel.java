package com.weather.service1.model;

/**
 * Mức lưu lượng sông TƯƠNG ĐỐI so với khí hậu 3 năm của chính trạm (không phải mức báo động chính thức BĐ1-BĐ3): NORMAL
 * (&lt; P90), HIGH (&ge; P90), VERY_HIGH (&ge; P98).
 */
public enum FloodLevel {
    NORMAL,
    HIGH,
    VERY_HIGH
}
