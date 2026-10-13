package com.weather.service1.mapper;

import com.weather.service1.dto.response.AdvisoryItemResponse;
import com.weather.service1.dto.response.AdvisoryListResponse;
import com.weather.service1.dto.response.RegionAdvisoryResponse;
import com.weather.service1.model.Advisory;
import com.weather.service1.model.CommuteOutlook;
import com.weather.service1.util.TimeUtils;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Chuyển cảnh báo đã đánh giá ({@link Advisory}) và mưa giờ đi làm ({@link CommuteOutlook}) -> DTO trả về. Tiêu đề / message
 * do service dịch rồi truyền vào; thời gian trả về theo ISO-8601 giờ Việt Nam.
 */
@Component
public class AdvisoryMapper {

    public AdvisoryItemResponse toItem(String regionCode, String regionName, Advisory a, String title) {
        return new AdvisoryItemResponse(regionCode, regionName, a.type(), a.level(), TimeUtils.iso(a.from()),
                TimeUtils.iso(a.to()), a.peakValue(), a.unit(), title);
    }

    /** {@code issuedAt} = lượt phát hành mới nhất (có thể null). */
    public AdvisoryListResponse toList(Instant issuedAt, int horizonHours, List<AdvisoryItemResponse> items) {
        return new AdvisoryListResponse(TimeUtils.iso(issuedAt), horizonHours, items);
    }

    public RegionAdvisoryResponse.Commute toCommute(CommuteOutlook c, String message) {
        return new RegionAdvisoryResponse.Commute(c.day(), c.date().toString(), c.start(), c.end(),
                c.maxPrecipitationProbability(), c.precipitationSum(), c.verdict(), message);
    }

    /** {@code issuedAt} = lượt phát hành đã dùng của tỉnh (có thể null). */
    public RegionAdvisoryResponse toRegion(String regionCode, String regionName, Instant issuedAt,
                                           List<AdvisoryItemResponse> items, List<RegionAdvisoryResponse.Commute> commute) {
        return new RegionAdvisoryResponse(regionCode, regionName, TimeUtils.iso(issuedAt), items, commute);
    }
}
