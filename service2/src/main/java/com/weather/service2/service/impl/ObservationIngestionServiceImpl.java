package com.weather.service2.service.impl;

import com.weather.service2.client.OpenMeteoForecastClient;
import com.weather.service2.component.IngestionRecorder;
import com.weather.service2.component.MetricsDerivation;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.ForecastJobs;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.constant.Ingestions;
import com.weather.service2.constant.MetricsSchema;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.model.ObservedWeatherHistory;
import com.weather.service2.model.WeatherDataSource;
import com.weather.service2.model.WeatherMetrics;
import com.weather.service2.repository.AdministrativeBoundaryRepository;
import com.weather.service2.repository.ObservedWeatherHistoryRepository;
import com.weather.service2.repository.WeatherDataSourceRepository;
import com.weather.service2.service.ObservationIngestionService;
import com.weather.service2.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Nạp quan trắc từ Open-Meteo Archive (ARCHIVE_VARIABLES) cho từng tỉnh (tâm tỉnh) vào observed_weather_history, gắn
 * meta.sourceCode = OPEN_METEO_ARCHIVE (bản ghi cũ mang OPEN_METEO vẫn được đọc và bị ghi đè dần).
 * Mỗi lượt GHI ĐÈ các giờ đã lưu trong khoảng nạp lại: số liệu gần đây của Archive còn được hiệu chỉnh, và bản phiên bản 1
 * (pressure = áp suất mặt đất) được thay bằng bản hiện hành (pressure = mực biển) nên đối chiếu không trộn hai loại áp suất.
 * Mốc không có số liệu nào (Archive chưa có) không ghi đè bản đã lưu.
 * <p>
 * Sau mỗi lượt: một bản raw_weather_ingestions (dataType TABLE, PROCESSED / FAILED) và cập nhật trạng thái nguồn
 * OPEN_METEO_ARCHIVE trong weather_data_sources (không ghi đè INACTIVE). Lượt FAILED khi mọi tỉnh đều lỗi hoặc không đọc
 * được danh sách tỉnh; một vài tỉnh lỗi vẫn là PROCESSED kèm errorMessage = lỗi gần nhất.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ObservationIngestionServiceImpl implements ObservationIngestionService {

    /** Định dạng mốc trong dataPath (UTC, tới giờ), vd. 2026-10-19T17Z. */
    private static final DateTimeFormatter PATH_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH'Z'")
            .withZone(ZoneOffset.UTC);

    private final OpenMeteoForecastClient client;
    private final AdministrativeBoundaryRepository boundaryRepository;
    private final ObservedWeatherHistoryRepository historyRepository;
    private final WeatherDataSourceRepository dataSourceRepository;
    private final IngestionRecorder recorder;
    private final MetricsDerivation derivation;
    private final AppProperties props;

    /** Lượt theo lịch và lượt thủ công không chạy chồng nhau trong một instance (cùng ghi đè một khoảng giờ). */
    private final ReentrantLock runLock = new ReentrantLock();

    @Override
    public boolean isSourceInactive() {
        try {
            return dataSourceRepository.findStatus(ForecastSources.OPEN_METEO_ARCHIVE)
                    .map(Ingestions.SOURCE_INACTIVE::equals)
                    .orElse(false);
        } catch (RuntimeException e) {
            log.warn("Không đọc được trạng thái nguồn {}: {}. Coi như đang bật.", ForecastSources.OPEN_METEO_ARCHIVE,
                    e.getMessage());
            return false;
        }
    }

    @Override
    public int ingestRecent() {
        runLock.lock();
        try {
            return runOnce();
        } finally {
            runLock.unlock();
        }
    }

    private int runOnce() {
        Instant started = Instant.now();
        ZoneId zone = TimeUtils.zone(props.getForecast().getTimezone());
        LocalDate today = TimeUtils.date(started, zone);
        int backfillDays = Math.max(1, props.getForecast().getObservationBackfillDays());
        LocalDate start = today.minusDays(backfillDays);
        LocalDate catchUpLimit = today.minusDays(Math.max(backfillDays, props.getForecast().getObservationCatchUpDays()));
        Instant startInstant = TimeUtils.startOfDay(start, zone);
        Instant endInstant = TimeUtils.startOfDay(today.plusDays(1), zone);
        // 00:00-07:00 giờ VN: ngày địa phương đã sang ngày mới nhưng Archive chỉ nhận tới ngày UTC hiện tại.
        LocalDate archiveEnd = TimeUtils.archiveEndDate(today, started);
        RunStats stats = new RunStats();
        stats.earliest = startInstant;

        List<AdministrativeBoundary> provinces;
        try {
            provinces = boundaryRepository.findMetaByLevel(AdministrativeBoundary.LEVEL_PROVINCE);
        } catch (RuntimeException e) {
            stats.lastError = e.getMessage();
            finish(started, false, dataPath(0, startInstant, endInstant), stats);
            throw e;
        }
        stats.provinces = provinces.size();
        for (AdministrativeBoundary province : provinces) {
            GeoJsonPoint center = province.getCentroid();
            if (center == null) {
                stats.skipped++;
                continue;
            }
            try {
                LocalDate from = catchUpStart(province.getId(), start, catchUpLimit, zone);
                Instant fromInstant = TimeUtils.startOfDay(from, zone);
                if (fromInstant.isBefore(stats.earliest)) {
                    stats.earliest = fromInstant;
                }
                List<OpenMeteoForecastClient.HourlyPoint> points = client.fetchArchive(
                        new OpenMeteoForecastClient.Location(province.getId(), center.getY(), center.getX()),
                        from, archiveEnd);
                List<ObservedWeatherHistory> batch = new ArrayList<>();
                for (OpenMeteoForecastClient.HourlyPoint p : points) {
                    if (p.time().isBefore(fromInstant) || !p.time().isBefore(endInstant) || isEmpty(p.metrics())) {
                        continue;
                    }
                    batch.add(ObservedWeatherHistory.builder()
                            .observedAt(p.time())
                            .meta(ObservedWeatherHistory.Meta.builder()
                                    .regionCode(province.getId())
                                    .granularity(ForecastSources.GRANULARITY_HOURLY)
                                    .sourceCode(ForecastSources.OPEN_METEO_ARCHIVE)
                                    .build())
                            .metrics(derivation.hourly(p.metrics()))
                            .metricsVersion(MetricsSchema.CURRENT_VERSION)
                            .build());
                }
                stats.hoursWritten += historyRepository.replaceHourly(province.getId(), batch);
                stats.succeeded++;
            } catch (RuntimeException e) {
                stats.failed++;
                stats.lastError = province.getId() + ": " + e.getMessage();
                log.warn("Nạp quan trắc cho {} lỗi: {}", province.getId(), e.getMessage());
            }
        }
        // Lượt lỗi khi mọi tỉnh có toạ độ đều lỗi; không có tỉnh nào để nạp vẫn coi là thành công (không có gì để làm).
        boolean ok = stats.failed == 0 || stats.succeeded > 0;
        finish(started, ok, dataPath(provinces.size(), stats.earliest, endInstant), stats);
        log.info("Nạp quan trắc: ghi {} giờ (thêm mới hoặc ghi đè) cho {} tỉnh, {} tỉnh lỗi", stats.hoursWritten,
                stats.succeeded, stats.failed);
        return stats.hoursWritten;
    }

    /**
     * Ngày bắt đầu nạp của một tỉnh: quan trắc mới nhất cũ hơn cửa sổ backfill (hệ thống tắt nhiều ngày) thì nạp lại từ ngày
     * đó (ngày dở dang được nạp lại), không quá {@code catchUpLimit}; còn lại (đủ mới hoặc chưa có gì) dùng cửa sổ backfill.
     */
    private LocalDate catchUpStart(String regionCode, LocalDate start, LocalDate catchUpLimit, ZoneId zone) {
        return historyRepository.findLatestHourlyTime(regionCode)
                .map(latest -> TimeUtils.date(latest, zone))
                .filter(lastDay -> lastDay.isBefore(start))
                .map(lastDay -> lastDay.isBefore(catchUpLimit) ? catchUpLimit : lastDay)
                .orElse(start);
    }

    /**
     * Cập nhật trạng thái nguồn rồi ghi nhật ký lượt chạy (bản raw_weather_ingestions xuất hiện = lượt đã kết thúc hẳn); lỗi
     * ghi chỉ log trong IngestionRecorder.
     */
    private void finish(Instant started, boolean ok, String dataPath, RunStats stats) {
        recorder.markSource(WeatherDataSource.openMeteoArchive(props.getForecast().getArchiveUrl(), Instant.now()), ok);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("provinces", stats.provinces);
        summary.put("succeeded", stats.succeeded);
        summary.put("failed", stats.failed);
        summary.put("skipped", stats.skipped);
        summary.put("hoursWritten", stats.hoursWritten);
        long durationMs = Instant.now().toEpochMilli() - started.toEpochMilli();
        recorder.record(new IngestionRecorder.Entry(ForecastSources.OPEN_METEO_ARCHIVE, Ingestions.TYPE_TABLE,
                ForecastJobs.OBSERVATION, started, ok ? Ingestions.PROCESSED : Ingestions.FAILED, dataPath,
                stats.lastError, durationMs, summary));
    }

    private static String dataPath(int provinces, Instant from, Instant to) {
        return "observed_weather_history " + ForecastSources.GRANULARITY_HOURLY + " " + provinces + " tỉnh, "
                + PATH_TIME.format(from) + ".." + PATH_TIME.format(to);
    }

    /** Mốc không có chỉ số cốt lõi nào (Archive trả null cho giờ chưa có số liệu). */
    private static boolean isEmpty(WeatherMetrics m) {
        return m == null || (m.temp() == null && m.humidity() == null && m.precipitation() == null
                && m.windSpeed() == null && m.pressure() == null);
    }

    /** Số liệu tóm tắt một lượt. */
    private static final class RunStats {
        private int provinces;
        private int succeeded;
        private int failed;
        private int skipped;
        private int hoursWritten;
        private String lastError;
        /** Mốc sớm nhất đã nạp trong lượt (khác cửa sổ backfill khi có tỉnh nạp bù). */
        private Instant earliest;
    }
}
