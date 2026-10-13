package com.weather.service1.model;

/**
 * Trạng thái mặt biển theo độ cao sóng có nghĩa (thang WMO / Douglas, mã cố định trả qua API): CALM &lt; 0,1 m, SMOOTH &lt; 0,5,
 * SLIGHT &lt; 1,25, MODERATE &lt; 2,5, ROUGH &lt; 4, VERY_ROUGH &lt; 6, HIGH &lt; 9, VERY_HIGH &lt; 14, còn lại PHENOMENAL (cận trên
 * cấu hình ở app.marine.sea-state.*).
 */
public enum SeaState {
    CALM,
    SMOOTH,
    SLIGHT,
    MODERATE,
    ROUGH,
    VERY_ROUGH,
    HIGH,
    VERY_HIGH,
    PHENOMENAL
}
