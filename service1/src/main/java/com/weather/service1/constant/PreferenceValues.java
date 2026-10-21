package com.weather.service1.constant;

import java.util.Set;

/**
 * Giá trị hợp lệ của tùy chọn cá nhân (UC6.4, user_preferences), trùng với frontend (constants/preferences.js, theme.js,
 * locales) và validator của database/mongodb/02_init_weather_db.js.
 */
public final class PreferenceValues {

    /** Đơn vị nhiệt độ: độ C / độ F. */
    public static final Set<String> TEMP_UNITS = Set.of("C", "F");
    /** Đơn vị gió: km/h / m/s. */
    public static final Set<String> WIND_UNITS = Set.of("kmh", "ms");
    /** Ngôn ngữ giao diện. */
    public static final Set<String> LANGUAGES = Set.of("vi", "en");
    /** Chế độ giao diện: tự động theo mặt trời / sáng / tối. */
    public static final Set<String> THEME_MODES = Set.of("auto", "light", "dark");

    private PreferenceValues() {
    }
}
