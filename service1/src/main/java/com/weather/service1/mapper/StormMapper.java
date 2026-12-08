package com.weather.service1.mapper;

import com.weather.service1.component.HazardScales;
import com.weather.service1.dto.response.StormListResponse;
import com.weather.service1.dto.response.StormResponse;
import com.weather.service1.model.TropicalCyclone;
import com.weather.service1.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Chuyển {@link TropicalCyclone} -> DTO (thời gian ISO-8601 +07:00). Các trường dùng riêng cho luật cảnh báo của điểm đường đi
 * (distanceKm, inEastSea, regionCodes) không trả qua API. Cấp (category) tính theo gió lúc trả (HazardScales), không lưu DB.
 */
@Component
@RequiredArgsConstructor
public class StormMapper {

    private final HazardScales scales;

    public StormResponse toResponse(TropicalCyclone s) {
        TropicalCyclone.TrackPoint p = s.getPosition();
        StormResponse.Position position = p == null ? null
                : new StormResponse.Position(TimeUtils.iso(p.time()), p.lat(), p.lon(), p.windKmh(), scales.stormCategory(p.windKmh()));
        List<StormResponse.TrackPoint> track = s.getTrack() == null ? List.of() : s.getTrack().stream()
                .map(t -> new StormResponse.TrackPoint(TimeUtils.iso(t.time()), t.lat(), t.lon(), t.windKmh(), scales.stormCategory(t.windKmh()),
                        t.forecast()))
                .toList();
        return new StormResponse(s.getId(), s.getName(), s.getAlertLevel(), s.isActive(), scales.stormCategory(s.getMaxWindKmh()), s.getMaxWindKmh(),
                s.isAffectsVietnam(), s.getNearestDistanceKm(), TimeUtils.iso(s.getStartedAt()), TimeUtils.iso(s.getUpdatedAt()),
                position, track, s.getCone());
    }

    public StormListResponse toList(Instant generatedAt, String source, List<StormResponse> storms) {
        return new StormListResponse(TimeUtils.iso(generatedAt), source, storms);
    }
}
