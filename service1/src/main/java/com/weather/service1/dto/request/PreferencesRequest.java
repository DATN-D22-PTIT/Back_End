package com.weather.service1.dto.request;

/**
 * Cập nhật tùy chọn cá nhân (PUT /api/v1/preferences, cập nhật từng phần): trường null / không gửi giữ giá trị hiện tại; tất
 * cả null -> 400 preferences.empty. Giá trị hợp lệ: constant/PreferenceValues; defaultRegionCode là mã tỉnh / thành phố.
 */
public record PreferencesRequest(String defaultRegionCode, String tempUnit, String windUnit, String language,
                                 String themeMode) {
}
