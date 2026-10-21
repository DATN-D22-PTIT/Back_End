package com.weather.service1.scheduler;

import com.weather.service1.component.DataSourceGuard;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.WeatherJobs;
import com.weather.service1.service.AdvisoryService;
import com.weather.service1.service.FloodService;
import com.weather.service1.service.GridService;
import com.weather.service1.service.MarineService;
import com.weather.service1.service.NotificationDispatchService;
import com.weather.service1.service.StormService;
import com.weather.service1.service.WeatherIngestionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.SyncTaskExecutor;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Job định kỳ bỏ lượt (không giành khóa, không chạy) khi nguồn dữ liệu của job đang INACTIVE. */
class WeatherSchedulerTest {

    private final WeatherIngestionService ingestion = mock(WeatherIngestionService.class);
    private final AdvisoryService advisories = mock(AdvisoryService.class);
    private final MarineService marine = mock(MarineService.class);
    private final StormService storms = mock(StormService.class);
    private final FloodService floods = mock(FloodService.class);
    private final NotificationDispatchService notifications = mock(NotificationDispatchService.class);
    private final JobLockManager locks = mock(JobLockManager.class);
    private final DataSourceGuard guard = mock(DataSourceGuard.class);
    private WeatherScheduler scheduler;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        props.getWeather().setSchedulerEnabled(true);
        scheduler = new WeatherScheduler(ingestion, advisories, marine, storms, floods, mock(GridService.class), notifications,
                props, new SyncTaskExecutor(), locks, guard);
        when(locks.tryAcquire(anyString(), any(), any())).thenReturn(true);
    }

    @Test
    void inactiveSourceSkipsItsJobs() {
        when(guard.isInactive("OPEN_METEO")).thenReturn(true);
        when(guard.isInactive("OPEN_METEO_MARINE")).thenReturn(true);
        when(guard.isInactive("GDACS")).thenReturn(true);
        when(guard.isInactive("OPEN_METEO_FLOOD")).thenReturn(true);

        scheduler.provinceJob();
        scheduler.gridForecastJob();
        scheduler.marineJob();
        scheduler.stormJob();
        scheduler.floodJob();
        scheduler.floodThresholdJob();

        verify(locks, never()).tryAcquire(anyString(), any(), any());
        verify(ingestion, never()).runProvinceJob();
        verify(ingestion, never()).runGridForecastJob();
        verify(marine, never()).runRefreshJob();
        verify(storms, never()).runRefreshJob();
        verify(floods, never()).runRefreshJob();
        verify(floods, never()).runThresholdJob();
        verify(advisories, never()).refresh();
    }

    @Test
    void activeSourceRunsNormally() {
        when(guard.isInactive(anyString())).thenReturn(false);
        when(marine.runRefreshJob()).thenReturn(3);

        scheduler.provinceJob();
        scheduler.marineJob();

        verify(locks).tryAcquire(eq(WeatherJobs.PROVINCE_CURRENT), any(), any());
        verify(ingestion).runProvinceJob();
        verify(marine).runRefreshJob();
        verify(advisories).refresh();
        verify(notifications).dispatchAdvisories();
    }
}
