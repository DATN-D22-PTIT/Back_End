package com.weather.service1.dto.response;

import com.weather.service1.model.CommuteOutlook;
import com.weather.service1.model.CommuteVerdict;

import java.util.List;

/**
 * Cảnh báo 48 giờ tới của một tỉnh kèm khả năng mưa trong khung giờ đi làm hôm nay / ngày mai
 * (GET /api/v1/map/advisories/{regionCode}). Khung giờ của hôm nay đã qua bị bỏ.
 */
public record RegionAdvisoryResponse(String regionCode, String regionName, String issuedAt, List<AdvisoryItemResponse> items,
                                     List<Commute> commute) {

    /**
     * Mưa trong một khung giờ đi làm: date = ngày địa phương (yyyy-MM-dd), start / end "HH:mm", maxPrecipitationProbability
     * (%, null khi nguồn không có), precipitationSum (mm); verdict là mã cố định, message đã dịch.
     */
    public record Commute(CommuteOutlook.Day day, String date, String start, String end, Double maxPrecipitationProbability,
                          double precipitationSum, CommuteVerdict verdict, String message) {
    }
}
