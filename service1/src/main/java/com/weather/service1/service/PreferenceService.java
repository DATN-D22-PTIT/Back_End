package com.weather.service1.service;

import com.weather.service1.dto.request.PreferencesRequest;
import com.weather.service1.dto.response.PreferencesResponse;

/**
 * Tùy chọn cá nhân của người dùng đăng nhập (UC6.4, user_preferences, _id = userId lấy từ access token): vị trí mặc định
 * (defaultRegionCode), đơn vị nhiệt độ / gió, ngôn ngữ, chế độ giao diện. Không đụng tới địa điểm yêu thích, giờ đi làm, cài
 * đặt thông báo. Thiếu userId -> 401 error.unauthorized.
 */
public interface PreferenceService {

    /** Tùy chọn đã lưu; chưa có bản ghi -> mọi trường null. */
    PreferencesResponse get(String userId);

    /**
     * Cập nhật từng phần (chỉ $set trường khác null, kèm updatedAt; chưa có bản ghi thì tạo): tempUnit C|F, windUnit kmh|ms,
     * language vi|en, themeMode auto|light|dark, defaultRegionCode mã tỉnh / thành phố; giá trị khác -> 400
     * preferences.&lt;trường&gt;.invalid (preferences.defaultRegion.invalid cho mã tỉnh); mọi trường null -> 400
     * preferences.empty. Trả tùy chọn sau khi lưu.
     */
    PreferencesResponse update(String userId, PreferencesRequest request);
}
