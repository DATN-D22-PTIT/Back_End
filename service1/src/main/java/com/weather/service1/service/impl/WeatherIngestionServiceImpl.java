package com.weather.service1.service.impl;

import com.weather.service1.client.OpenMeteoClient;
import com.weather.service1.client.OpenMeteoClient.CurrentWeather;
import com.weather.service1.client.OpenMeteoClient.Location;
import com.weather.service1.client.OpenMeteoClient.PointForecast;
import com.weather.service1.component.IngestionRecorder;
import com.weather.service1.component.SpecialZones;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.WeatherJobs;
import com.weather.service1.mapper.RegionWeatherMapper;
import com.weather.service1.mapper.WeatherGridDataMapper;
import com.weather.service1.mapper.WeatherGridForecastMapper;
import com.weather.service1.model.GridPoint;
import com.weather.service1.model.RegionWeatherCurrent;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.model.WeatherGridData;
import com.weather.service1.model.WeatherGridForecast;
import com.weather.service1.repository.RegionWeatherCurrentRepository;
import com.weather.service1.repository.WeatherGridDataRepository;
import com.weather.service1.repository.WeatherGridForecastRepository;
import com.weather.service1.repository.support.BulkResult;
import com.weather.service1.service.GridService;
import com.weather.service1.service.WeatherIngestionService;
import com.weather.service1.service.WeatherSnapshotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Gọi {@link OpenMeteoClient}, ghi region_weather_current / weather_grid_forecast / weather_grid_data, làm mới
 * {@link WeatherSnapshotService}, ghi raw_weather_ingestions và trạng thái weather_data_sources.OPEN_METEO
 * ({@link IngestionRecorder}). Mỗi job không chạy chồng (AtomicBoolean).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeatherIngestionServiceImpl implements WeatherIngestionService {

    private final OpenMeteoClient client;
    private final RegionWeatherCurrentRepository regionRepository;
    private final WeatherGridDataRepository gridDataRepository;
    private final WeatherGridForecastRepository forecastRepository;
    private final UnitCatalog catalog;
    private final SpecialZones zones;
    private final GridService grid;
    private final AppProperties props;
    private final WeatherSnapshotService snapshots;
    private final RegionWeatherMapper regionWeatherMapper;
    private final WeatherGridDataMapper gridDataMapper;
    private final WeatherGridForecastMapper forecastMapper;
    private final IngestionRecorder recorder;

    private final AtomicBoolean provinceRunning = new AtomicBoolean();
    private final AtomicBoolean gridRunning = new AtomicBoolean();

    @Override
    public int runProvinceJob() {
        if (!provinceRunning.compareAndSet(false, true)) {
            return -1;
        }
        Instant started = Instant.now();
        try {
            List<Location> land = provinceLocations();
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
            recorder.record(WeatherDataSource.OPEN_METEO, WeatherJobs.PROVINCE_CURRENT, started, IngestionRecorder.PROCESSED, null,
                    Map.of("requested", land.size() + sea.size(), "received", results.size(), "written", regions.size(),
                            "observedAt", observedAt == null ? "" : observedAt.toString()));
            markSource(true);
            log.info("Thời tiết tỉnh: ghi {} bản ghi region_weather_current (observedAt {})", regions.size(), observedAt);
            return regions.size();
        } catch (RuntimeException e) {
            log.warn("Job thời tiết tỉnh lỗi: {}", e.toString());
            recorder.record(WeatherDataSource.OPEN_METEO, WeatherJobs.PROVINCE_CURRENT, started, IngestionRecorder.FAILED,
                    e.getMessage(), Map.of());
            markSource(false);
            return 0;
        } finally {
            provinceRunning.set(false);
        }
    }

    @Override
    public int runGridForecastJob() {
        if (!gridRunning.compareAndSet(false, true)) {
            return -1;
        }
        Instant started = Instant.now();
        try {
            AppProperties.Weather w = props.getWeather();
            List<GridPoint> points = grid.points();
            List<Location> provinces = provinceLocations();
            Set<String> provinceIds = provinces.stream().map(Location::id).collect(Collectors.toSet());
            List<Location> land = new ArrayList<>(points.stream().filter(p -> !p.sea())
                    .map(p -> new Location(p.getId(), p.lat(), p.lon())).toList());
            land.addAll(provinces);
            List<Location> sea = points.stream().filter(GridPoint::sea).map(p -> new Location(p.getId(), p.lat(), p.lon())).toList();
            List<PointForecast> results = new ArrayList<>(client.hourly(land, false, w.getGridForecastPastHours(),
                    w.getGridForecastHours()));
            if (!sea.isEmpty()) {
                results.addAll(client.hourly(sea, true, w.getGridForecastPastHours(), w.getGridForecastHours()));
            }
            Instant issuedAt = Instant.now();
            Instant hourStart = issuedAt.truncatedTo(ChronoUnit.HOURS);
            List<WeatherGridForecast> records = new ArrayList<>();
            List<WeatherGridData> current = new ArrayList<>();
            Map<String, Instant> latestObserved = latestGridObservations();
            TreeSet<Instant> hours = new TreeSet<>();
            for (PointForecast f : results) {
                String id = f.location().id();
                String kind = provinceIds.contains(id) ? WeatherGridForecast.KIND_PROVINCE : WeatherGridForecast.KIND_GRID;
                for (OpenMeteoClient.HourlyMetrics h : f.hours()) {
                    records.add(forecastMapper.toModel(id, kind, h.time(), issuedAt, h.metrics()));
                    hours.add(h.time());
                    if (kind.equals(WeatherGridForecast.KIND_GRID) && h.time().equals(hourStart)
                            && !Objects.equals(latestObserved.get(id), hourStart)) {
                        current.add(gridDataMapper.toModel(id, h.time(), h.metrics(), WeatherDataSource.OPEN_METEO));
                    }
                }
            }
            BulkResult written = forecastRepository.upsertAll(records);
            if (!current.isEmpty()) {
                gridDataRepository.insertAll(current);
            }
            snapshots.refreshGrid();
            snapshots.refreshForecast(hours);
            recorder.record(WeatherDataSource.OPEN_METEO, WeatherJobs.GRID_FORECAST, started, IngestionRecorder.PROCESSED, null,
                    Map.of("requested", land.size() + sea.size(), "received", results.size(), "forecastRecords", records.size(),
                            "upserted", written.upserted(), "modified", written.modified(), "rejected", written.rejected(),
                            "gridData", current.size()));
            markSource(true);
            log.info("Dự báo lưới: {} điểm, ghi {} giờ dự báo (từ chối {}), {} bản ghi weather_grid_data", results.size(),
                    records.size(), written.rejected(), current.size());
            return records.size();
        } catch (RuntimeException e) {
            log.warn("Job dự báo lưới lỗi: {}", e.toString());
            recorder.record(WeatherDataSource.OPEN_METEO, WeatherJobs.GRID_FORECAST, started, IngestionRecorder.FAILED,
                    e.getMessage(), Map.of());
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
    public Optional<Instant> latestGridForecastIssue() {
        return forecastRepository.findFirstByOrderByIssuedAtDesc().map(WeatherGridForecastRepository.IssuedAtView::getIssuedAt);
    }

    /** Tâm 34 tỉnh (cùng điểm cho job tỉnh 15 phút và điểm tỉnh của dự báo lưới). */
    private List<Location> provinceLocations() {
        return catalog.provinces().stream().map(p -> new Location(p.code(), p.lat(), p.lon())).toList();
    }

    /** observedAt mới nhất của mỗi điểm lưới trong weather_grid_data (trong app.weather.grid-lookback); lỗi -> rỗng. */
    private Map<String, Instant> latestGridObservations() {
        Map<String, Instant> out = new HashMap<>();
        try {
            Instant since = Instant.now().minus(props.getWeather().getGridLookback());
            gridDataRepository.findLatestPerGridSince(since).forEach(l -> out.put(l.gridId(), l.observedAt()));
        } catch (RuntimeException e) {
            log.debug("Không đọc được weather_grid_data mới nhất: {}", e.getMessage());
        }
        return out;
    }

    private void markSource(boolean ok) {
        recorder.markSource(WeatherDataSource.openMeteo(props.getWeather().getOpenMeteoUrl(), Instant.now()), ok);
    }
}
