package com.weather.service2.model;

import java.util.List;

/** Ảnh chụp đối chiếu ngày để cache Hazelcast. */
public record CompareSnapshot(
        String locationId,
        String yesterdayDate,
        String todayDate,
        String todayBasis,
        boolean available,
        Double stationDistanceKm,
        List<Metric> metrics) {

    public record Metric(
            String metric,
            String unit,
            Double yesterday,
            Double today,
            Double delta,
            String trend) {
    }
}
