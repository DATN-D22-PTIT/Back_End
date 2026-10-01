package com.weather.service1.service.impl;

import com.weather.service1.client.OpenMeteoClient;
import com.weather.service1.client.OpenMeteoClient.CurrentWeather;
import com.weather.service1.client.OpenMeteoClient.Location;
import com.weather.service1.component.SpecialZones;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.WeatherJobs;
import com.weather.service1.mapper.RegionWeatherMapper;
import com.weather.service1.mapper.WeatherGridDataMapper;
import com.weather.service1.model.GridPoint;
import com.weather.service1.model.RawWeatherIngestion;
import com.weather.service1.model.RegionWeatherCurrent;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.model.WeatherGridData;
import com.weather.service1.model.WeatherSnapshotEntry;
import com.weather.service1.repository.RawWeatherIngestionRepository;
import com.weather.service1.repository.RegionWeatherCurrentRepository;
import com.weather.service1.repository.WeatherDataSourceRepository;
import com.weather.service1.repository.WeatherGridDataRepository;
import com.weather.service1.service.GridService;
import com.weather.service1.service.WeatherIngestionService;
import com.weather.service1.service.WeatherSnapshotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Gọi {@link OpenMeteoClient}, ghi region_weather_current / weather_grid_data, làm mới {@link WeatherSnapshotService},
 * ghi raw_weather_ingestions và trạng thái weather_data_sources.OPEN_METEO. Mỗi job không chạy chồng (AtomicBoolean).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeatherIngestionServiceImpl implements WeatherIngestionService {

    private final OpenMeteoClient client;
    private final RegionWeatherCurrentRepository regionRepository;
    private final WeatherGridDataRepository gridDataRepository;
    private final RawWeatherIngestionRepository rawRepository;
    private final WeatherDataSourceRepository dataSourceRepository;
    private final UnitCatalog catalog;
    private final SpecialZones zones;
    private final GridService grid;
    private final AppProperties props;
    private final WeatherSnapshotService snapshots;
    private final RegionWeatherMapper regionWeatherMapper;
    private final WeatherGridDataMapper gridDataMapper;

    private final AtomicBoolean provinceRunning = new AtomicBoolean();
    private final AtomicBoolean gridRunning = new AtomicBoolean();

    @Override
    public int runProvinceJob() {
        if (!provinceRunning.compareAndSet(false, true)) {
            return -1;
        }
        Instant started = Instant.now();
        try {
            List<Location> land = catalog.provinces().stream()
                    .map(p -> new Location(p.code(), p.lat(), p.lon())).toList();
            List<Location> sea = new ArrayList<>();
            for (SpecialZones.Zone z : zones.zones()) {
                catalog.commune(z.communeCode()).ifPresent(c -> sea.add(new Location(c.code(), c.lat(), c.lon())));
            }
            List<CurrentWeather> results = new ArrayList<>(client.current(land, false));
            if (!sea.isEmpty()) {
                results.addAll(client.current(sea, true));
            }
            Instant now = Instant.now();
            List<RegionWeatherCurrent> regions = new ArrayList<>();
            for (CurrentWeather r : results) {
                regions.add(regionWeatherMapper.toModel(r, WeatherDataSource.OPEN_METEO, now));
            }
            regionRepository.replaceAll(regions);
            snapshots.refreshRegions();
            Instant observedAt = results.stream().map(CurrentWeather::observedAt).max(Comparator.naturalOrder()).orElse(null);
            logIngestion(WeatherJobs.PROVINCE_CURRENT, started, "PROCESSED", null,
                    Map.of("requested", land.size() + sea.size(), "received", results.size(), "written", regions.size(),
                            "observedAt", observedAt == null ? "" : observedAt.toString()));
            markSource(true);
            log.info("Thời tiết tỉnh: ghi {} bản ghi region_weather_current (observedAt {})", regions.size(), observedAt);
            return regions.size();
        } catch (RuntimeException e) {
            log.warn("Job thời tiết tỉnh lỗi: {}", e.toString());
            logIngestion(WeatherJobs.PROVINCE_CURRENT, started, "FAILED", e.getMessage(), Map.of());
            markSource(false);
            return 0;
        } finally {
            provinceRunning.set(false);
        }
    }

    @Override
    public int runGridJob() {
        if (!gridRunning.compareAndSet(false, true)) {
            return -1;
        }
        Instant started = Instant.now();
        try {
            List<GridPoint> points = grid.points();
            List<Location> land = points.stream().filter(p -> !p.sea()).map(p -> new Location(p.getId(), p.lat(), p.lon())).toList();
            List<Location> sea = points.stream().filter(GridPoint::sea).map(p -> new Location(p.getId(), p.lat(), p.lon())).toList();
            List<CurrentWeather> results = new ArrayList<>(client.current(land, false));
            if (!sea.isEmpty()) {
                results.addAll(client.current(sea, true));
            }
            Map<String, WeatherSnapshotEntry> latest = snapshots.loadGrid().values();
            List<WeatherGridData> records = new ArrayList<>();
            for (CurrentWeather r : results) {
                WeatherSnapshotEntry prev = latest.get(r.location().id());
                if (prev != null && Objects.equals(prev.observedAt(), r.observedAt())) {
                    continue;
                }
                records.add(gridDataMapper.toModel(r, WeatherDataSource.OPEN_METEO));
            }
            if (!records.isEmpty()) {
                gridDataRepository.insertAll(records);
            }
            snapshots.refreshGrid();
            logIngestion(WeatherJobs.GRID_CURRENT, started, "PROCESSED", null,
                    Map.of("requested", land.size() + sea.size(), "received", results.size(), "written", records.size()));
            markSource(true);
            log.info("Thời tiết lưới: {} điểm, ghi {} bản ghi weather_grid_data", results.size(), records.size());
            return records.size();
        } catch (RuntimeException e) {
            log.warn("Job thời tiết lưới lỗi: {}", e.toString());
            logIngestion(WeatherJobs.GRID_CURRENT, started, "FAILED", e.getMessage(), Map.of());
            markSource(false);
            return 0;
        } finally {
            gridRunning.set(false);
        }
    }

    @Override
    public Optional<Instant> latestProvinceUpdate() {
        return regionRepository.findFirstByOrderByUpdatedAtDesc().map(RegionWeatherCurrentRepository.UpdatedAtView::getUpdatedAt);
    }

    @Override
    public Optional<Instant> latestGridObservation() {
        return gridDataRepository.findFirstByOrderByObservedAtDesc().map(WeatherGridDataRepository.ObservedAtView::getObservedAt);
    }

    private void logIngestion(String job, Instant started, String status, String error, Map<String, Object> summary) {
        try {
            Instant now = Instant.now();
            rawRepository.insert(RawWeatherIngestion.builder()
                    .sourceCode(WeatherDataSource.OPEN_METEO)
                    .dataType("JSON")
                    .collectedAt(started)
                    .regionCode(null)
                    .status(status)
                    .dataPath(null)
                    .errorMessage(error == null ? null : truncate(error, 500))
                    .processedAt(now)
                    .createdAt(now)
                    .content(new RawWeatherIngestion.Content(job, "service1", now.toEpochMilli() - started.toEpochMilli(), summary))
                    .build());
        } catch (RuntimeException e) {
            log.warn("Không ghi được raw_weather_ingestions: {}", e.getMessage());
        }
    }

    private void markSource(boolean ok) {
        try {
            Instant now = Instant.now();
            dataSourceRepository.updateSyncStatus(WeatherDataSource.openMeteo(props.getWeather().getOpenMeteoUrl(), now),
                    ok ? "ACTIVE" : "ERROR", ok, now);
        } catch (RuntimeException e) {
            log.warn("Không cập nhật được weather_data_sources: {}", e.getMessage());
        }
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
