package com.weather.service1.dto.response;

import com.weather.service1.model.CommuteOutlook;

import java.util.List;

/**
 * Cảnh báo 48 giờ tới của một tỉnh kèm khả năng mưa trong khung giờ đi làm hôm nay / ngày mai
 * (GET /api/v1/map/advisories/{regionCode}). Khung giờ của hôm nay đã qua bị bỏ.
 */
public record RegionAdvisoryResponse(String regionCode, String regionName, String issuedAt, List<AdvisoryItemResponse> items,
                                     List<Commute> commute) {

    /**
     * Mưa trong một khung giờ đi làm: date = ngày địa phương (yyyy-MM-dd), start / end "HH:mm", maxPrecipitationProbability
     * (%, null khi nguồn không có), precipitationSum (mm), message đã dịch (chỉ nêu số liệu, không kết luận).
     */
    public record Commute(CommuteOutlook.Day day, String date, String start, String end, Double maxPrecipitationProbability,
                          double precipitationSum, String message) {
    }
}
