package com.weather.service1.model;

import java.time.LocalDate;

/**
 * Khả năng mưa trong một khung giờ đi làm của hôm nay / ngày mai (không phải @Document): xác suất mưa lớn nhất (%, null khi
 * nguồn không có) và tổng lượng mưa (mm) của các giờ trong khung.
 */
public record CommuteOutlook(Day day, LocalDate date, String start, String end, Double maxPrecipitationProbability,
                             double precipitationSum, CommuteVerdict verdict) {

    /** Ngày theo giờ địa phương (app.weather.timezone). */
    public enum Day {
        TODAY,
        TOMORROW
    }
}
