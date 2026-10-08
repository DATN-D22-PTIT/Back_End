package com.weather.service1.mapper;

import com.weather.service1.client.AirQualityClient;
import com.weather.service1.dto.response.AirQualityResponse;
import com.weather.service1.model.AirQualityLevel;
import com.weather.service1.model.AirQualityPoint;
import com.weather.service1.util.TimeUtils;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Một mốc giờ của Open-Meteo Air Quality -> {@link AirQualityPoint} (US AQI làm tròn, chất chi phối = chỉ số thành phần lớn nhất),
 * và {@link AirQualityPoint} -> DTO trả về. Mức / nhãn mức do service tính và dịch rồi truyền vào.
 */
@Component
public class AirQualityMapper {

    public AirQualityPoint toPoint(AirQualityClient.Hour h) {
        return new AirQualityPoint(h.time(), h.usAqi() == null ? null : (int) Math.round(h.usAqi()), dominant(h.subIndices()),
                h.pm25(), h.pm10(), h.ozone(), h.nitrogenDioxide(), h.sulphurDioxide(), h.carbonMonoxide(), h.dust(), h.uvIndex());
    }

    public AirQualityResponse.Current toCurrent(AirQualityPoint p, AirQualityLevel level, String levelLabel) {
        return new AirQualityResponse.Current(TimeUtils.iso(p.time()), p.aqi(), level, levelLabel, p.dominantPollutant(),
                p.pm25(), p.pm10(), p.o3(), p.no2(), p.so2(), p.co(), p.dust(), p.uvIndex());
    }

    public AirQualityResponse.Hour toHour(AirQualityPoint p, AirQualityLevel level) {
        return new AirQualityResponse.Hour(TimeUtils.iso(p.time()), p.aqi(), level, p.pm25(), p.pm10(), p.o3(), p.uvIndex());
    }

    /** {@code generatedAt} = lúc lấy dữ liệu từ nguồn. */
    public AirQualityResponse toResponse(String regionCode, String regionName, Instant generatedAt, String source, boolean stale,
                                         AirQualityResponse.Current current, List<AirQualityResponse.Hour> hourly) {
        return new AirQualityResponse(regionCode, regionName, TimeUtils.iso(generatedAt), source, stale, current, hourly);
    }

    /** Mã chất có chỉ số thành phần lớn nhất (bằng nhau: theo thứ tự {@link AirQualityClient#POLLUTANTS}); không có -> null. */
    private static String dominant(List<Double> subIndices) {
        String best = null;
        double max = Double.NEGATIVE_INFINITY;
        for (int i = 0; subIndices != null && i < subIndices.size() && i < AirQualityClient.POLLUTANTS.size(); i++) {
            Double v = subIndices.get(i);
            if (v != null && v > max) {
                max = v;
                best = AirQualityClient.POLLUTANTS.get(i);
            }
        }
        return best;
    }
}
