package com.weather.service2.service.impl;

import com.weather.service2.client.OpenMeteoForecastClient;
import com.weather.service2.component.ForecastRefreshPolicy;
import com.weather.service2.component.ForecastRefreshTracker;
import com.weather.service2.component.MetricsDerivation;
import com.weather.service2.component.RegionLocks;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.constant.MetricsSchema;
import com.weather.service2.model.DailyForecast;
import com.weather.service2.model.HourlyForecast;
import com.weather.service2.model.WeatherMetrics;
import com.weather.service2.repository.DailyForecastRepository;
import com.weather.service2.repository.HourlyForecastRepository;
import com.weather.service2.repository.HourlyForecastRepositoryCustom;
import com.weather.service2.repository.support.BulkResult;
import com.weather.service2.service.ForecastArchiveService;
import com.weather.service2.service.ForecastIngestionService;
import com.weather.service2.service.ForecastSnapshotService;
import com.weather.service2.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.Lock;

/**
 * Nạp dự báo từ Open-Meteo: chỉ gọi khi dữ liệu cũ (cửa sổ theo cấp vùng) hoặc thuộc phiên bản bộ chỉ số cũ; tính chỉ số thêm
 * (giờ: cloudBase, thunderRisk; ngày: tổng hợp từ giờ + Mặt Trăng).
 * <p>
 * Thứ tự ghi để người đọc không bao giờ thấy cửa sổ rỗng: upsert lượt mới -> lưu forecast_archive (tỉnh) -> xóa các lượt cũ
 * cùng nguồn -> dựng lại ảnh chụp cache. Trong lúc hai lượt cùng tồn tại, người đọc (ForecastSnapshotService) lấy lượt có
 * issuedAt mới nhất cho mỗi mốc. Các request cùng vùng trong một instance xếp hàng qua {@link RegionLocks}: request vào sau
 * thấy dữ liệu vừa nạp và không gọi nguồn lần nữa.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ForecastIngestionServiceImpl implements ForecastIngestionService {

    private final OpenMeteoForecastClient client;
    private final HourlyForecastRepository hourlyRepository;
    private final DailyForecastRepository dailyRepository;
    private final ForecastSnapshotService snapshots;
    private final ForecastArchiveService archiveService;
    private final ForecastRefreshPolicy refreshPolicy;
    private final ForecastRefreshTracker refreshTracker;
    private final RegionLocks regionLocks;
    private final MetricsDerivation derivation;
    private final AppProperties props;

    @Override
    public Instant ensureFresh(String regionCode, double lat, double lon) {
        Optional<Instant> fresh = freshIssue(regionCode);
        if (fresh.isPresent()) {
            return fresh.get();
        }
        Lock lock = regionLocks.forRegion(regionCode);
        lock.lock();
        try {
            // Request khác cùng vùng có thể vừa nạp xong trong lúc chờ khóa: kiểm tra lại trước khi gọi nguồn.
            fresh = freshIssue(regionCode);
            if (fresh.isPresent()) {
                return fresh.get();
            }
            return refresh(regionCode, lat, lon);
        } finally {
            lock.unlock();
        }
    }

    /** issuedAt của lượt mới nhất nếu còn trong cửa sổ làm mới và đúng phiên bản bộ chỉ số; ngược lại rỗng. */
    private Optional<Instant> freshIssue(String regionCode) {
        Instant now = Instant.now();
        HourlyForecastRepositoryCustom.LatestIssue latest = hourlyRepository
                .latestIssue(regionCode, ForecastSources.EXTERNAL_API, ForecastSources.OPEN_METEO).orElse(null);
        if (latest != null && MetricsSchema.isCurrent(latest.metricsVersion())
                && latest.issuedAt().isAfter(now.minus(refreshPolicy.refreshWindow(regionCode)))) {
            return Optional.of(latest.issuedAt());
        }
        return Optional.empty();
    }

    /** Gọi nguồn + ghi lượt mới; mỗi lượt (thành công / lỗi) được đếm vào nhật ký nạp gộp theo cửa sổ. */
    private Instant refresh(String regionCode, double lat, double lon) {
        long startedNanos = System.nanoTime();
        WrittenIssue written;
        try {
            written = writeNewIssue(regionCode, lat, lon);
        } catch (RuntimeException e) {
            refreshTracker.recordFailure(regionCode, e.getMessage(), elapsedMillis(startedNanos));
            throw e;
        }
        refreshTracker.recordSuccess(regionCode, written.archived(), elapsedMillis(startedNanos));
        return written.issuedAt();
    }

    private WrittenIssue writeNewIssue(String regionCode, double lat, double lon) {
        // Mongo lưu thời điểm tới mili giây: cắt issuedAt cho khớp, để "xóa issuedAt < lượt mới" không xóa nhầm chính lượt mới.
        Instant issuedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        OpenMeteoForecastClient.Forecast forecast =
                client.fetchForecast(new OpenMeteoForecastClient.Location(regionCode, lat, lon));
        ZoneId zone = TimeUtils.zone(props.getForecast().getTimezone());

        List<HourlyForecast> hours = new ArrayList<>(forecast.hourly().size());
        Map<LocalDate, List<WeatherMetrics>> byDay = new HashMap<>();
        for (OpenMeteoForecastClient.HourlyPoint p : forecast.hourly()) {
            WeatherMetrics metrics = derivation.hourly(p.metrics());
            byDay.computeIfAbsent(TimeUtils.date(p.time(), zone), d -> new ArrayList<>()).add(metrics);
            hours.add(HourlyForecast.builder()
                    .regionCode(regionCode)
                    .forecastTime(p.time())
                    .issuedAt(issuedAt)
                    .metrics(metrics)
                    .metricsVersion(MetricsSchema.CURRENT_VERSION)
                    .sourceType(ForecastSources.EXTERNAL_API)
                    .sourceCode(ForecastSources.OPEN_METEO)
                    .createdAt(issuedAt)
                    .build());
        }
        List<DailyForecast> days = new ArrayList<>(forecast.daily().size());
        for (OpenMeteoForecastClient.DailyPoint p : forecast.daily()) {
            LocalDate date = LocalDate.parse(p.date());
            days.add(DailyForecast.builder()
                    .regionCode(regionCode)
                    .forecastDate(p.date())
                    .issuedAt(issuedAt)
                    .metrics(derivation.daily(p.metrics(), date, zone, byDay.getOrDefault(date, List.of())))
                    .metricsVersion(MetricsSchema.CURRENT_VERSION)
                    .sourceType(ForecastSources.EXTERNAL_API)
                    .sourceCode(ForecastSources.OPEN_METEO)
                    .createdAt(issuedAt)
                    .build());
        }

        // 1) Ghi lượt mới trước (người đọc vẫn thấy lượt cũ cho tới khi lượt mới có trong DB).
        BulkResult hourlyResult = hourlyRepository.upsertAll(hours);
        BulkResult dailyResult = dailyRepository.upsertAll(days);
        // 2) Lưu chuỗi dự báo tỉnh cho huấn luyện AI trước khi lượt cũ bị xóa (lỗi chỉ log).
        boolean archived = archiveService.archive(regionCode, issuedAt, hours);
        // 3) Xóa lượt cũ cùng nguồn (kể cả phiên bản bộ chỉ số cũ). Lượt mới bị từ chối một phần thì giữ lượt cũ để bù chỗ
        //    thiếu; lượt nạp thành công sau sẽ dọn.
        deleteOlderIssues(regionCode, issuedAt, hourlyResult, dailyResult);
        snapshots.refreshHourly(regionCode);
        snapshots.refreshDaily(regionCode);
        log.debug("Đã nạp dự báo Open-Meteo cho {}: {} giờ, {} ngày", regionCode, hours.size(), days.size());
        return new WrittenIssue(issuedAt, archived);
    }

    private void deleteOlderIssues(String regionCode, Instant issuedAt, BulkResult hourlyResult, BulkResult dailyResult) {
        if (hourlyResult.rejected() == 0) {
            hourlyRepository.deleteOlderThan(regionCode, ForecastSources.EXTERNAL_API, ForecastSources.OPEN_METEO, issuedAt);
        } else {
            log.warn("Dự báo giờ {} bị từ chối {} mốc (vd. {}), giữ lượt cũ", regionCode, hourlyResult.rejected(),
                    hourlyResult.rejections().get(0).message());
        }
        if (dailyResult.rejected() == 0) {
            dailyRepository.deleteOlderThan(regionCode, ForecastSources.EXTERNAL_API, ForecastSources.OPEN_METEO, issuedAt);
        } else {
            log.warn("Dự báo ngày {} bị từ chối {} mốc (vd. {}), giữ lượt cũ", regionCode, dailyResult.rejected(),
                    dailyResult.rejections().get(0).message());
        }
    }

    private static long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000L;
    }

    /** Lượt vừa ghi: issuedAt và đã lưu forecast_archive hay chưa. */
    private record WrittenIssue(Instant issuedAt, boolean archived) {
    }
}
