package com.weather.service1.model;

/**
 * Cấp bão theo gió duy trì lớn nhất (thang Việt Nam, QĐ 18/2021/QĐ-TTg; cận dưới km/h ở app.storm.category.*): LOW (&lt; 39,
 * dưới cấp 6), TROPICAL_DEPRESSION (áp thấp nhiệt đới, cấp 6-7, 39-61), STORM (bão, cấp 8-9, 62-88), SEVERE_STORM (bão mạnh,
 * cấp 10-11, 89-117), VERY_SEVERE_STORM (bão rất mạnh, cấp 12-13, 118-149), SUPER_TYPHOON (siêu bão, từ cấp 14, &ge; 150).
 */
public enum StormCategory {
    LOW,
    TROPICAL_DEPRESSION,
    STORM,
    SEVERE_STORM,
    VERY_SEVERE_STORM,
    SUPER_TYPHOON
}
