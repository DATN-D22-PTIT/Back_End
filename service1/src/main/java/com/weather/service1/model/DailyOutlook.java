package com.weather.service1.model;

import java.time.LocalDate;
import java.util.List;

/**
 * Tóm tắt dự báo một ngày địa phương của một tỉnh cho bản tin sáng (không phải @Document): nhiệt độ thấp / cao nhất (°C), xác suất
 * mưa lớn nhất (%, null khi nguồn không có), tổng lượng mưa (mm) từ chuỗi dự báo theo giờ của service2; advisories = cảnh báo
 * đang hiệu lực của tỉnh giao với ngày đó, mức cao nhất trước.
 */
public record DailyOutlook(String regionCode, LocalDate date, double tempMin, double tempMax, Double maxPrecipitationProbability,
                           double precipitationSum, List<Advisory> advisories) {

    public DailyOutlook {
        advisories = advisories == null ? List.of() : List.copyOf(advisories);
    }
}
