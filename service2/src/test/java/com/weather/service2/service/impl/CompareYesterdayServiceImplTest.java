package com.weather.service2.service.impl;

import com.weather.service2.cache.GeoCache;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.CacheNames;
import com.weather.service2.mapper.ForecastMapper;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.model.CompareSnapshot;
import com.weather.service2.model.HourlyForecastSnapshot;
import com.weather.service2.repository.AdministrativeBoundaryRepository;
import com.weather.service2.repository.ObservedWeatherHistoryRepository;
import com.weather.service2.service.ForecastIngestionService;
import com.weather.service2.service.ForecastSnapshotService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** UC2.5: trúng cache thì không ghi lại (không kéo dài TTL), chỉ ghi khi dựng mới. */
class CompareYesterdayServiceImplTest {

    private final AdministrativeBoundaryRepository boundaries = mock(AdministrativeBoundaryRepository.class);
    private final ObservedWeatherHistoryRepository history = mock(ObservedWeatherHistoryRepository.class);
    private final ForecastIngestionService ingestion = mock(ForecastIngestionService.class);
    private final ForecastSnapshotService snapshots = mock(ForecastSnapshotService.class);
    private final ForecastMapper mapper = mock(ForecastMapper.class);
    private final GeoCache cache = mock(GeoCache.class);
    private final AppProperties props = new AppProperties();
    private CompareYesterdayServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new CompareYesterdayServiceImpl(boundaries, history, ingestion, snapshots, mapper, cache, props);
        when(boundaries.findDetailById("01")).thenReturn(Optional.of(AdministrativeBoundary.builder()
                .id("01").level("PROVINCE").centroid(new GeoJsonPoint(105.8, 21.0)).build()));
        when(history.findHourly(anyString(), any(), any())).thenReturn(List.of());
        when(snapshots.hourly("01")).thenReturn(new HourlyForecastSnapshot("01", "Asia/Ho_Chi_Minh", Instant.now(),
                "OPEN_METEO", List.of(), 2));
    }

    @Test
    void trung_cache_khong_ghi_lai_va_khong_dung_lai() {
        CompareSnapshot cached = new CompareSnapshot("01", "2026-10-19", "2026-10-20", "FORECAST", false, null, List.of());
        when(cache.getJson(eq(CacheNames.COMPARE), anyString(), eq(CompareSnapshot.class))).thenReturn(Optional.of(cached));

        service.compare("01");
        service.compare("01");

        verify(cache, never()).putJson(anyString(), anyString(), any(), any());
        verify(ingestion, never()).ensureFresh(anyString(), anyDouble(), anyDouble());
        verify(mapper, times(2)).toCompare(eq(cached), any());
    }

    @Test
    void thieu_cache_dung_moi_va_ghi_mot_lan() {
        when(cache.getJson(eq(CacheNames.COMPARE), anyString(), eq(CompareSnapshot.class))).thenReturn(Optional.empty());

        service.compare("01");

        verify(ingestion).ensureFresh("01", 21.0, 105.8);
        verify(cache, times(1)).putJson(eq(CacheNames.COMPARE), anyString(), any(CompareSnapshot.class),
                eq(props.getForecast().getCompareCacheTtl()));
    }
}
