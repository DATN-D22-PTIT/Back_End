package com.weather.service1.service;

import com.weather.service1.dto.response.AirQualityResponse;

/**
 * Chất lượng không khí của tỉnh từ Open-Meteo Air Quality API (dữ liệu CAMS) tại tâm tỉnh (cùng điểm với thời tiết hiện tại của
 * tỉnh). Mức theo thang US AQI với ngưỡng app.air-quality.levels.*; level là mã cố định, levelLabel dịch theo Accept-Language.
 */
public interface AirQualityService {

    /**
     * Mốc hiện tại + {@code hours} giờ từ giờ hiện tại (không truyền: app.air-quality.default-hours; lớn hơn
     * app.air-quality.max-hours -> max-hours, nhỏ hơn 1 -> 1; nguồn có ít giờ hơn thì trả ít hơn). Chuỗi của tỉnh cache ở
     * Hazelcast air-quality: còn mới (app.air-quality.cache-ttl) thì dùng luôn, không thì gọi Open-Meteo (mỗi tỉnh một lời gọi
     * cùng lúc); Open-Meteo lỗi thì trả bản cũ (stale = true, giữ tối đa app.air-quality.stale-ttl) và không gọi lại tỉnh đó
     * trong app.air-quality.retry-after-failure. Tỉnh không tồn tại -> 404 boundary.province.notFound; Open-Meteo lỗi và không
     * có bản cũ -> 503 airQuality.unavailable.
     */
    AirQualityResponse region(String regionCode, Integer hours);
}
