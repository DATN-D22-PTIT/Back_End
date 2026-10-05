package com.weather.service1.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.AdvisoryType;

import java.util.List;

/**
 * Địa điểm yêu thích của người dùng (GET / PUT /api/v1/geo/favorites, PUT /api/v1/geo/favorites/commute): các tỉnh theo
 * thứ tự đã lưu kèm thời tiết hiện tại và cảnh báo đang hiệu lực, cùng khung giờ đi làm (của người dùng, chưa lưu thì khung
 * mặc định).
 */
public record FavoritesResponse(List<Region> regions, List<Window> commuteWindows) {

    /** Một tỉnh yêu thích; weather = null khi chưa có thời tiết hiện tại. */
    public record Region(String regionCode, String regionName, Weather weather, List<AdvisoryBadge> advisories) {
    }

    /** Thời tiết hiện tại tóm tắt (region_weather_current); precipitationProbability bỏ khi nguồn không có. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Weather(Double temp, Integer weatherCode, Boolean isDay, Double precipitationProbability) {
    }

    /** Cảnh báo đang hiệu lực (title đã dịch). */
    public record AdvisoryBadge(AdvisoryType type, AdvisoryLevel level, String title) {
    }

    /** Khung giờ đi làm "HH:mm". */
    public record Window(String start, String end) {
    }
}
