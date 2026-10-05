package com.weather.service1.mapper;

import com.weather.service1.dto.request.CommuteWindowsRequest;
import com.weather.service1.dto.response.AdvisoryItemResponse;
import com.weather.service1.dto.response.FavoritesResponse;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.WeatherMetrics;
import com.weather.service1.model.WeatherSnapshotEntry;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Chuyển đổi tùy chọn người dùng (user_preferences): khung giờ trong request -> {@link CommuteWindow}; tỉnh yêu thích (kèm
 * thời tiết hiện tại và cảnh báo đã dịch do service nạp trước) -> {@link FavoritesResponse}.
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

    public FavoritesResponse toResponse(List<FavoritesResponse.Region> regions, List<CommuteWindow> windows) {
        return new FavoritesResponse(regions, windows.stream().map(w -> new FavoritesResponse.Window(w.start(), w.end())).toList());
    }
}
