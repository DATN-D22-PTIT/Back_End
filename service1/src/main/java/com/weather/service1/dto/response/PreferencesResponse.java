package com.weather.service1.dto.response;

import java.time.Instant;

/**
 * Tùy chọn cá nhân của người dùng (GET / PUT /api/v1/preferences). Trường null = chưa lưu trên server (frontend dùng giá trị
 * cục bộ / mặc định). defaultRegion lấy từ danh mục tỉnh (tên, điểm nằm trong tỉnh); mã đã lưu không còn hợp lệ -> null.
 */
public record PreferencesResponse(DefaultRegion defaultRegion, String tempUnit, String windUnit, String language,
                                  String themeMode, Instant updatedAt) {

    /** Vị trí mặc định: mã tỉnh, tên tỉnh, tọa độ một điểm trong tỉnh. */
    public record DefaultRegion(String code, String name, double lat, double lon) {
    }
}
