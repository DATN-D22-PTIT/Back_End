package com.weather.service1.mapper;

import com.weather.service1.client.FloodClient;
import com.weather.service1.dto.response.FloodListResponse;
import com.weather.service1.dto.response.FloodStationResponse;
import com.weather.service1.dto.response.FloodThresholdsResponse;
import com.weather.service1.model.FloodLevel;
import com.weather.service1.model.RiverDischarge;
import com.weather.service1.model.RiverStation;
import com.weather.service1.util.TimeUtils;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Chuyển đổi lũ sông: cấu hình trạm -> {@link RiverStation}, kết quả Open-Meteo Flood -> {@link RiverDischarge}, bản ghi -> DTO.
 * Mức lũ, ngày hôm nay / đỉnh do service tính rồi truyền vào; thời gian trả về theo ISO-8601 +07:00.
 */
@Component
public class FloodMapper {

    /** Thông tin trạm theo cấu hình (thresholds do job ngưỡng ghi riêng). */
    public RiverStation toStation(String id, String name, String river, String provinceCode, double lat, double lon,
                                  Double referenceDischarge, Instant updatedAt) {
        return RiverStation.builder()
                .id(id)
                .name(name)
                .river(river)
                .provinceCode(provinceCode)
                .location(new GeoJsonPoint(lon, lat))
                .referenceDischarge(referenceDischarge)
                .updatedAt(updatedAt)
                .build();
    }

    /** Lưu lượng theo ngày của một trạm -> bản ghi river_discharge (ghi đè cả bản ghi). */
    public RiverDischarge toDischarge(String stationId, String provinceCode, FloodClient.StationDaily d, Instant issuedAt) {
        return RiverDischarge.builder()
                .id(stationId)
                .provinceCode(provinceCode)
                .issuedAt(issuedAt)
                .daily(d.days().stream().map(x -> new RiverDischarge.Day(x.date().toString(), x.discharge(), x.max(), x.min()))
                        .toList())
                .build();
    }

    public FloodThresholdsResponse toThresholds(RiverStation.Thresholds t) {
        return t == null ? new FloodThresholdsResponse(null, null, null) : new FloodThresholdsResponse(t.p50(), t.p90(), t.p98());
    }

    /** Một trạm của danh sách: {@code today} / {@code peak} có thể null khi chưa có số liệu. */
    public FloodListResponse.Station toListStation(RiverStation s, RiverDischarge.Day today, FloodLevel level,
                                                   RiverDischarge.Day peak, FloodLevel peakLevel) {
        return new FloodListResponse.Station(s.getId(), s.getName(), s.getRiver(), s.getProvinceCode(), lat(s), lon(s),
                today == null ? null : new FloodListResponse.Today(today.date(), today.discharge()), level,
                peak == null ? null : new FloodListResponse.Peak(peak.date(), peak.discharge(), peakLevel),
                toThresholds(s.getThresholds()));
    }

    public FloodListResponse toList(Instant generatedAt, String source, List<FloodListResponse.Station> stations) {
        return new FloodListResponse(TimeUtils.iso(generatedAt), source, stations);
    }

    public FloodStationResponse.Day toDay(RiverDischarge.Day d, boolean forecast) {
        return new FloodStationResponse.Day(d.date(), d.discharge(), d.dischargeMax(), d.dischargeMin(), forecast);
    }

    public FloodStationResponse toDetail(RiverStation s, FloodLevel level, Instant generatedAt, String source,
                                         List<FloodStationResponse.Day> daily) {
        return new FloodStationResponse(new FloodStationResponse.Station(s.getId(), s.getName(), s.getRiver(), s.getProvinceCode(),
                lat(s), lon(s), level, toThresholds(s.getThresholds())), TimeUtils.iso(generatedAt), source, daily);
    }

    private static double lat(RiverStation s) {
        return s.getLocation() == null ? 0 : s.getLocation().getY();
    }

    private static double lon(RiverStation s) {
        return s.getLocation() == null ? 0 : s.getLocation().getX();
    }
}
