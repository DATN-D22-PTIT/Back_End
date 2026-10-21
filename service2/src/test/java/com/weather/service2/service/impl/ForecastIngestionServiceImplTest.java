package com.weather.service2.service.impl;

import com.weather.service2.client.OpenMeteoForecastClient;
import com.weather.service2.component.ForecastRefreshPolicy;
import com.weather.service2.component.ForecastRefreshTracker;
import com.weather.service2.component.MetricsDerivation;
import com.weather.service2.component.RegionLocks;
import com.weather.service2.config.AppProperties;
import com.weather.service2.exception.ForecastUpstreamException;
import com.weather.service2.model.DailyMetrics;
import com.weather.service2.model.WeatherMetrics;
import com.weather.service2.repository.DailyForecastRepository;
import com.weather.service2.repository.HourlyForecastRepository;
import com.weather.service2.repository.HourlyForecastRepositoryCustom;
import com.weather.service2.repository.support.BulkResult;
import com.weather.service2.service.ForecastArchiveService;
import com.weather.service2.service.ForecastSnapshotService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Thứ tự ghi của một lượt nạp (lượt mới -> archive -> xóa lượt cũ: người đọc không thấy cửa sổ rỗng), issuedAt cắt tới mili
 * giây, nhật ký nạp, và khóa theo vùng (hai request đồng thời cùng vùng chỉ gọi nguồn một lần).
 */
class ForecastIngestionServiceImplTest {

    private final OpenMeteoForecastClient client = mock(OpenMeteoForecastClient.class);
    private final HourlyForecastRepository hourly = mock(HourlyForecastRepository.class);
    private final DailyForecastRepository daily = mock(DailyForecastRepository.class);
    private final ForecastSnapshotService snapshots = mock(ForecastSnapshotService.class);
    private final ForecastArchiveService archive = mock(ForecastArchiveService.class);
    private final ForecastRefreshTracker tracker = mock(ForecastRefreshTracker.class);
    private final MetricsDerivation derivation = mock(MetricsDerivation.class);
    private final AppProperties props = new AppProperties();
    private ForecastIngestionServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ForecastIngestionServiceImpl(client, hourly, daily, snapshots, archive,
                new ForecastRefreshPolicy(props), tracker, new RegionLocks(props), derivation, props);
        Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS);
        WeatherMetrics m = WeatherMetrics.builder().temp(25.0).build();
        when(client.fetchForecast(any())).thenReturn(new OpenMeteoForecastClient.Forecast(
                List.of(new OpenMeteoForecastClient.HourlyPoint(hour, m),
                        new OpenMeteoForecastClient.HourlyPoint(hour.plus(Duration.ofHours(1)), m)),
                List.of(new OpenMeteoForecastClient.DailyPoint("2026-10-20", DailyMetrics.builder().build()))));
        when(derivation.hourly(any())).thenAnswer(inv -> inv.getArgument(0));
        when(derivation.daily(any(), any(), any(), anyList())).thenAnswer(inv -> inv.getArgument(0));
        when(hourly.upsertAll(anyList())).thenReturn(BulkResult.EMPTY);
        when(daily.upsertAll(anyList())).thenReturn(BulkResult.EMPTY);
        when(archive.archive(anyString(), any(), anyList())).thenReturn(true);
        when(hourly.latestIssue(anyString(), anyString(), anyString())).thenReturn(Optional.empty());
    }

    @Test
    void ghi_luot_moi_va_archive_truoc_khi_xoa_luot_cu() {
        Instant issuedAt = service.ensureFresh("01", 21.0, 105.8);

        assertThat(issuedAt).isEqualTo(issuedAt.truncatedTo(ChronoUnit.MILLIS));
        InOrder order = inOrder(hourly, daily, archive, snapshots, tracker);
        order.verify(hourly).upsertAll(anyList());
        order.verify(daily).upsertAll(anyList());
        order.verify(archive).archive(eq("01"), eq(issuedAt), anyList());
        order.verify(hourly).deleteOlderThan("01", "EXTERNAL_API", "OPEN_METEO", issuedAt);
        order.verify(daily).deleteOlderThan("01", "EXTERNAL_API", "OPEN_METEO", issuedAt);
        order.verify(snapshots).refreshHourly("01");
        order.verify(snapshots).refreshDaily("01");
        order.verify(tracker).recordSuccess(eq("01"), eq(true), anyLong());
    }

    @Test
    void luot_moi_bi_tu_choi_thi_giu_luot_cu() {
        when(hourly.upsertAll(anyList())).thenReturn(new BulkResult(1, 0,
                List.of(new BulkResult.Rejection("01|x", 121, "Document failed validation"))));

        Instant issuedAt = service.ensureFresh("01", 21.0, 105.8);

        verify(hourly, never()).deleteOlderThan(anyString(), anyString(), anyString(), any());
        verify(daily).deleteOlderThan("01", "EXTERNAL_API", "OPEN_METEO", issuedAt);
    }

    @Test
    void nguon_loi_ghi_nhan_that_bai_va_khong_xoa_gi() {
        when(client.fetchForecast(any())).thenThrow(new ForecastUpstreamException("down", null));

        assertThatThrownBy(() -> service.ensureFresh("01", 21.0, 105.8)).isInstanceOf(ForecastUpstreamException.class);

        verify(tracker).recordFailure(eq("01"), eq("down"), anyLong());
        verify(tracker, never()).recordSuccess(anyString(), anyBoolean(), anyLong());
        verify(hourly, never()).deleteOlderThan(anyString(), anyString(), anyString(), any());
        verify(archive, never()).archive(anyString(), any(), anyList());
    }

    @Test
    void con_moi_thi_khong_goi_nguon() {
        when(hourly.latestIssue("01", "EXTERNAL_API", "OPEN_METEO"))
                .thenReturn(Optional.of(new HourlyForecastRepositoryCustom.LatestIssue(Instant.now(), 2)));

        service.ensureFresh("01", 21.0, 105.8);

        verify(client, never()).fetchForecast(any());
    }

    @Test
    void hai_request_dong_thoi_cung_vung_chi_goi_nguon_mot_lan() throws Exception {
        AtomicReference<Instant> written = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch inUpstream = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        // latestIssue phản ánh lượt đã ghi: request thứ hai (chờ khóa) kiểm tra lại và thấy dữ liệu mới.
        when(hourly.latestIssue(anyString(), anyString(), anyString())).thenAnswer(inv -> Optional.ofNullable(written.get())
                .map(t -> new HourlyForecastRepositoryCustom.LatestIssue(t, 2)));
        when(hourly.upsertAll(anyList())).thenAnswer(inv -> {
            written.set(Instant.now());
            return BulkResult.EMPTY;
        });
        OpenMeteoForecastClient.Forecast forecast = client.fetchForecast(null);
        when(client.fetchForecast(any())).thenAnswer(inv -> {
            calls.incrementAndGet();
            inUpstream.countDown();
            release.await(5, TimeUnit.SECONDS);
            return forecast;
        });

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> service.ensureFresh("01", 21.0, 105.8));
            assertThat(inUpstream.await(5, TimeUnit.SECONDS)).isTrue();
            var second = pool.submit(() -> service.ensureFresh("01", 21.0, 105.8));
            Thread.sleep(100);
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(calls.get()).isEqualTo(1);
    }
}
