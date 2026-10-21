package com.weather.simulation.repository;

import com.weather.simulation.model.WeatherDataSource;

import java.time.Instant;

public interface WeatherDataSourceRepositoryCustom {

    /**
     * $set các trường quản trị (name, type, connectionMethod, endpointUrl, coverageArea, config) và updatedAt; không đụng
     * status / lastSyncAt (do job ghi). false nếu không có nguồn.
     */
    boolean updateAdminFields(WeatherDataSource source, Instant now);

    /** $set status + updatedAt. false nếu không có nguồn. */
    boolean updateStatus(String code, String status, Instant now);
}
