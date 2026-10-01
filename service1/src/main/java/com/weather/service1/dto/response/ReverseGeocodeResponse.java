package com.weather.service1.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Kết quả reverse geocode; specialZone = HOANG_SA | TRUONG_SA | null. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ReverseGeocodeResponse(double lat, double lon, boolean insideVietnam, String specialZone,
                                     ProvinceRef province, CommuneRef commune, String address, String displayName,
                                     WeatherBrief weather) {

    /** Bản sao với tọa độ gốc của request và thời tiết hiện tại (phần địa lý lấy từ cache). */
    public ReverseGeocodeResponse with(double newLat, double newLon, WeatherBrief newWeather) {
        return new ReverseGeocodeResponse(newLat, newLon, insideVietnam, specialZone, province, commune, address,
                displayName, newWeather);
    }

    /** Tỉnh/thành trong kết quả reverse geocode. */
    public record ProvinceRef(String code, String name) {
    }

    /** Xã/phường/đặc khu trong kết quả reverse geocode. */
    public record CommuneRef(String code, String name, String fullName, String unitType) {
    }

    /** Thời tiết hiện tại tóm tắt kèm kết quả reverse geocode. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record WeatherBrief(Double temp, Double humidity, Double cloudCover, Double windSpeed, Double windDirection,
                               Double precipitation, Integer weatherCode, String observedAt) {
    }
}
