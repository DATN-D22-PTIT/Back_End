package com.weather.service1.mapper;

import com.weather.service1.client.MarineClient;
import com.weather.service1.dto.response.MarineListResponse;
import com.weather.service1.dto.response.MarinePointResponse;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.MarineForecast;
import com.weather.service1.model.SeaState;
import com.weather.service1.util.TimeUtils;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Chuyển đổi dự báo biển: kết quả Open-Meteo Marine -> {@link MarineForecast} (dòng chảy km/h -> m/s), bản ghi -> DTO. Tên
 * điểm, trạng thái biển và mức cảnh báo do service tính / dịch rồi truyền vào; thời gian trả về theo ISO-8601 +07:00.
 */
@Component
public class MarineMapper {

    private static final double KMH_TO_MS = 1 / 3.6;

    /** Dự báo của một điểm cấu hình -> bản ghi marine_forecasts (ghi đè cả bản ghi). */
    public MarineForecast toModel(String id, String provinceCode, String kind, double lat, double lon,
                                  MarineClient.PointForecast f, Instant issuedAt) {
        return MarineForecast.builder()
                .id(id)
                .provinceCode(provinceCode)
                .kind(kind)
                .lat(lat)
                .lon(lon)
                .gridLat(f.gridLat())
                .gridLon(f.gridLon())
                .issuedAt(issuedAt)
                .hourly(f.hours().stream().map(h -> new MarineForecast.Hour(h.time(), h.waveHeight(), h.waveDirection(),
                        h.wavePeriod(), h.windWaveHeight(), h.swellWaveHeight(), h.swellWaveDirection(), h.swellWavePeriod(),
                        h.seaSurfaceTemperature(), ms(h.currentVelocityKmh()), h.currentDirection(), h.seaLevel())).toList())
                .daily(f.days().stream().map(d -> new MarineForecast.Day(d.date(), d.waveHeightMax(), d.waveDirectionDominant(),
                        d.wavePeriodMax())).toList())
                .build();
    }

    /** Một điểm của danh sách: {@code hour} = giờ hiện tại (null khi thiếu: mọi chỉ số null). */
    public MarineListResponse.Point toListPoint(MarineForecast f, String name, MarineForecast.Hour hour, SeaState seaState,
                                                AdvisoryLevel warning) {
        MarineForecast.Hour h = hour == null ? empty() : hour;
        return new MarineListResponse.Point(f.getId(), name, f.getProvinceCode(), f.getKind(), f.getLat(), f.getLon(),
                TimeUtils.iso(h.time()), h.waveHeight(), h.waveDirection(), h.wavePeriod(), h.windWaveHeight(),
                h.swellWaveHeight(), h.swellWaveDirection(), h.swellWavePeriod(), h.seaSurfaceTemperature(),
                h.currentVelocity(), h.currentDirection(), h.seaLevel(), seaState, warning);
    }

    public MarineListResponse toList(Instant generatedAt, String source, List<MarineListResponse.Point> points) {
        return new MarineListResponse(TimeUtils.iso(generatedAt), source, points);
    }

    public MarinePointResponse.PointRef toPointRef(MarineForecast f, String name) {
        return new MarinePointResponse.PointRef(f.getId(), name, f.getProvinceCode(), f.getKind(), f.getLat(), f.getLon());
    }

    public MarinePointResponse.Hour toHour(MarineForecast.Hour h, SeaState seaState, AdvisoryLevel warning) {
        return new MarinePointResponse.Hour(TimeUtils.iso(h.time()), h.waveHeight(), h.waveDirection(), h.wavePeriod(),
                h.windWaveHeight(), h.swellWaveHeight(), h.swellWaveDirection(), h.swellWavePeriod(), h.seaSurfaceTemperature(),
                h.currentVelocity(), h.currentDirection(), h.seaLevel(), seaState, warning);
    }

    public MarinePointResponse.Day toDay(MarineForecast.Day d) {
        return new MarinePointResponse.Day(d.date(), d.waveHeightMax(), d.waveDirectionDominant(), d.wavePeriodMax());
    }

    public MarinePointResponse toDetail(MarinePointResponse.PointRef point, Instant generatedAt, String source,
                                        List<MarinePointResponse.Hour> hourly, List<MarinePointResponse.Day> daily) {
        return new MarinePointResponse(point, TimeUtils.iso(generatedAt), source, hourly, daily);
    }

    private static MarineForecast.Hour empty() {
        return new MarineForecast.Hour(null, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static Double ms(Double kmh) {
        return kmh == null ? null : Math.round(kmh * KMH_TO_MS * 100) / 100.0;
    }
}
