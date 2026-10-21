package com.weather.service1.mapper;

import com.weather.service1.component.UnitCatalog;
import com.weather.service1.dto.request.CommuteWindowsRequest;
import com.weather.service1.dto.response.AdvisoryItemResponse;
import com.weather.service1.dto.response.FavoritesResponse;
import com.weather.service1.dto.response.PreferencesResponse;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.UserPreference;
import com.weather.service1.model.WeatherMetrics;
import com.weather.service1.model.WeatherSnapshotEntry;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Chuyển đổi tùy chọn người dùng (user_preferences): khung giờ trong request -> {@link CommuteWindow}; tỉnh yêu thích (kèm
 * thời tiết hiện tại và cảnh báo đã dịch do service nạp trước) -> {@link FavoritesResponse}; tùy chọn cá nhân ->
 * {@link PreferencesResponse}.
 */
@Component
public class UserPreferenceMapper {

    public CommuteWindow toModel(CommuteWindowsRequest.Window w) {
        return new CommuteWindow(w.start() == null ? null : w.start().trim(), w.end() == null ? null : w.end().trim());
    }

    /** Một tỉnh yêu thích; {@code weather} null hoặc thiếu metrics -> weather = null. */
    public FavoritesResponse.Region toRegion(String regionCode, String regionName, WeatherSnapshotEntry weather,
                                             List<AdvisoryItemResponse> advisories) {
        FavoritesResponse.Weather w = null;
        if (weather != null && weather.metrics() != null) {
            WeatherMetrics m = weather.metrics();
            w = new FavoritesResponse.Weather(m.temp(), m.weatherCode(), m.isDay(), m.precipitationProbability());
        }
        return new FavoritesResponse.Region(regionCode, regionName, w, advisories.stream()
                .map(a -> new FavoritesResponse.AdvisoryBadge(a.type(), a.level(), a.title())).toList());
    }

    /**
     * Tùy chọn cá nhân; {@code pref} null (chưa có bản ghi) -> mọi trường null. {@code region}: tỉnh của defaultRegionCode đã tra
     * trong danh mục (null khi chưa chọn / mã không còn hợp lệ).
     */
    public PreferencesResponse toPreferences(UserPreference pref, UnitCatalog.ProvinceInfo region) {
        PreferencesResponse.DefaultRegion defaultRegion = region == null ? null
                : new PreferencesResponse.DefaultRegion(region.code(), region.name(), region.lat(), region.lon());
        if (pref == null) {
            return new PreferencesResponse(defaultRegion, null, null, null, null, null);
        }
        return new PreferencesResponse(defaultRegion, pref.getTempUnit(), pref.getWindUnit(), pref.getLanguage(),
                pref.getThemeMode(), pref.getUpdatedAt());
    }

    public FavoritesResponse toResponse(List<FavoritesResponse.Region> regions, List<CommuteWindow> windows) {
        return new FavoritesResponse(regions, windows.stream().map(w -> new FavoritesResponse.Window(w.start(), w.end())).toList());
    }
}
