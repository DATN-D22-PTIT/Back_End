package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.client.GdacsClient;
import com.weather.service1.component.HazardScales;
import com.weather.service1.component.IngestionRecorder;
import com.weather.service1.component.VietnamTerritory;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.WeatherJobs;
import com.weather.service1.constant.WeatherSources;
import com.weather.service1.dto.response.StormListResponse;
import com.weather.service1.dto.response.StormResponse;
import com.weather.service1.mapper.StormMapper;
import com.weather.service1.model.TropicalCyclone;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.repository.TropicalCycloneRepository;
import com.weather.service1.service.StormService;
import com.weather.service1.util.GeoMathUtils;
import com.weather.service1.util.SovereigntyUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Bão / áp thấp nhiệt đới: job gọi {@link GdacsClient} (danh sách TC + đường đi của lượt mới nhất), tính cấp theo
 * {@link HazardScales}, khoảng cách / Biển Đông / tỉnh ven biển gần đường đi theo {@link VietnamTerritory}, ghi đè
 * tropical_cyclones. API đọc MongoDB.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StormServiceImpl implements StormService {

    private final GdacsClient client;
    private final TropicalCycloneRepository repository;
    private final StormMapper mapper;
    private final HazardScales scales;
    private final VietnamTerritory territory;
    private final IngestionRecorder recorder;
    private final AppProperties props;

    private final AtomicBoolean running = new AtomicBoolean();

    @Override
    public int runRefreshJob() {
        if (!running.compareAndSet(false, true)) {
            return -1;
        }
        Instant started = Instant.now();
        AppProperties.StormProps sp = props.getStorm();
        try {
            Instant now = Instant.now();
            LocalDate to = LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(1);
            LocalDate from = to.minusDays(Math.max(1, sp.getRecentDays()) + 1L);
            List<GdacsClient.Event> events = client.events(from, to);
            Instant recent = now.minus(Duration.ofDays(Math.max(1, sp.getRecentDays())));
            List<GdacsClient.Event> candidates = events.stream()
                    .filter(e -> e.current() || (e.to() != null && !e.to().isBefore(recent)))
                    .filter(e -> e.lat() == null || inBox(sp.getSearchBox(), e.lat(), e.lon()))
                    .toList();
            Map<String, TropicalCyclone> stored = repository.findAllById(candidates.stream().map(GdacsClient.Event::eventId).toList())
                    .stream().collect(Collectors.toMap(TropicalCyclone::getId, Function.identity()));
            Set<String> currentIds = new HashSet<>();
            List<TropicalCyclone> docs = new ArrayList<>();
            int fetched = 0;
            int failed = 0;
            for (GdacsClient.Event e : candidates) {
                if (e.current()) {
                    currentIds.add(e.eventId());
                }
                TropicalCyclone old = stored.get(e.eventId());
                if (old != null && Objects.equals(old.getEpisodeId(), e.episodeId()) && old.getTrack() != null) {
                    // Lượt GDACS không đổi: dùng lại đường đi đã tính, chỉ cập nhật trạng thái.
                    docs.add(rebuild(old, e, now));
                    continue;
                }
                if (fetched > 0) {
                    sleep(sp.getRequestDelay());
                }
                fetched++;
                try {
                    GdacsClient.Track track = client.track(e.eventId(), e.episodeId());
                    if (track.points().isEmpty() || track.points().stream().noneMatch(p -> inBox(sp.getBox(), p.lat(), p.lon()))) {
                        continue;
                    }
                    docs.add(build(e, track, now));
                } catch (RuntimeException ex) {
                    failed++;
                    log.warn("Không lấy được đường đi bão {} (lượt {}) từ GDACS: {}", e.eventId(), e.episodeId(), ex.getMessage());
                    if (old != null) {
                        docs.add(rebuild(old, e, now));
                    }
                }
            }
            repository.replaceAll(docs);
            long deactivated = repository.deactivateExcept(currentIds, now);
            recorder.record(WeatherDataSource.GDACS, WeatherJobs.STORM_TRACKS, started, IngestionRecorder.PROCESSED, null,
                    Map.of("events", events.size(), "candidates", candidates.size(), "written", docs.size(),
                            "trackFetched", fetched, "trackFailed", failed, "deactivated", deactivated));
            markSource(true);
            log.info("Bão (GDACS): {} sự kiện TC, ghi {} bão trong khu vực ({} active, tải {} đường đi, lỗi {})", events.size(),
                    docs.size(), docs.stream().filter(TropicalCyclone::isActive).count(), fetched, failed);
            return docs.size();
        } catch (RuntimeException e) {
            log.warn("Job bão (GDACS) lỗi: {}", e.toString());
            recorder.record(WeatherDataSource.GDACS, WeatherJobs.STORM_TRACKS, started, IngestionRecorder.FAILED, e.getMessage(),
                    Map.of());
            markSource(false);
            return 0;
        } finally {
            running.set(false);
        }
    }

    @Override
    public Optional<Instant> latestFetch() {
        return repository.findFirstByOrderByFetchedAtDesc().map(TropicalCycloneRepository.FetchedAtView::getFetchedAt);
    }

    @Override
    public StormListResponse list(Integer days) {
        AppProperties.StormProps sp = props.getStorm();
        int d = Math.min(Math.max(1, sp.getMaxDays()), Math.max(1, days == null ? sp.getRecentDays() : days));
        List<TropicalCyclone> storms = repository.findByActiveTrueOrUpdatedAtGreaterThanEqualOrderByUpdatedAtDesc(
                Instant.now().minus(Duration.ofDays(d)));
        Instant generatedAt = latestFetch().orElse(null);
        return mapper.toList(generatedAt, WeatherSources.GDACS_LABEL, storms.stream().map(mapper::toResponse).toList());
    }

    @Override
    public StormResponse storm(String id) {
        String key = id == null ? "" : id.trim();
        return repository.findById(key).map(mapper::toResponse)
                .orElseThrow(() -> AppException.notFound("storm.notFound", key));
    }

    @Override
    public List<TropicalCyclone> activeStorms() {
        return repository.findByActiveTrue();
    }

    /** Dựng bản ghi từ đường đi mới của GDACS. */
    TropicalCyclone build(GdacsClient.Event e, GdacsClient.Track track, Instant now) {
        AppProperties.StormProps sp = props.getStorm();
        GdacsClient.Point current = track.current().orElseThrow();
        List<TropicalCyclone.TrackPoint> points = new ArrayList<>();
        TropicalCyclone.TrackPoint position = null;
        for (GdacsClient.Point p : track.points()) {
            boolean forecast = p.time().isAfter(current.time());
            boolean upcoming = !p.time().isBefore(current.time());
            double distance = GeoMathUtils.round(territory.distanceKm(p.lat(), p.lon()), 1);
            TropicalCyclone.TrackPoint tp = new TropicalCyclone.TrackPoint(p.time(), p.lat(), p.lon(), round1(p.windKmh()),
                    scales.stormCategory(p.windKmh()), forecast, distance, territory.inEastSea(p.lat(), p.lon()),
                    upcoming ? territory.nearRegions(p.lat(), p.lon(), sp.getRegionKm()) : List.of());
            points.add(tp);
            if (p == current) {
                position = tp;
            }
        }
        Double maxWind = points.stream().filter(p -> !p.forecast() && p.windKmh() != null)
                .map(TropicalCyclone.TrackPoint::windKmh).max(Double::compare).orElse(null);
        TropicalCyclone s = TropicalCyclone.builder()
                .id(e.eventId())
                .episodeId(e.episodeId())
                .name(name(e))
                .alertLevel(e.alertLevel() == null ? null : e.alertLevel().toUpperCase(Locale.ROOT))
                .maxWindKmh(maxWind)
                .category(scales.stormCategory(maxWind))
                .startedAt(e.from() != null ? e.from() : points.get(0).time())
                .updatedAt(e.to() != null ? e.to() : current.time())
                .position(position)
                .track(points)
                .cone(track.cone())
                .build();
        return rebuild(s, e, now);
    }

    /**
     * Trạng thái theo event list: active, mức cảnh báo, fetchedAt; affectsVietnam / nearestDistanceKm theo vị trí hiện tại + dự
     * báo (bão đã tan: không ảnh hưởng, khoảng cách theo cả đường đi, bỏ nón dự báo).
     */
    private TropicalCyclone rebuild(TropicalCyclone s, GdacsClient.Event e, Instant now) {
        AppProperties.StormProps sp = props.getStorm();
        boolean active = e.current();
        Instant positionTime = s.getPosition() == null ? null : s.getPosition().time();
        List<TropicalCyclone.TrackPoint> relevant = s.getTrack().stream()
                .filter(p -> !active || positionTime == null || !p.time().isBefore(positionTime)).toList();
        Double nearest = relevant.stream().map(TropicalCyclone.TrackPoint::distanceKm).filter(Objects::nonNull)
                .min(Double::compare).orElse(null);
        boolean affects = active && relevant.stream()
                .anyMatch(p -> p.inEastSea() || (p.distanceKm() != null && p.distanceKm() <= sp.getAffectKm()));
        s.setActive(active);
        s.setAffectsVietnam(affects);
        s.setNearestDistanceKm(nearest);
        if (e.alertLevel() != null) {
            s.setAlertLevel(e.alertLevel().toUpperCase(Locale.ROOT));
        }
        if (!active) {
            s.setCone(null);
        }
        s.setFetchedAt(now);
        return s;
    }

    /** eventname của GDACS bỏ hậu tố năm ("KAJIKI-25" -> "KAJIKI"); tên không an toàn (chủ quyền) -> mã sự kiện. */
    private static String name(GdacsClient.Event e) {
        String raw = e.name() == null || e.name().isBlank() ? e.eventId() : e.name().trim();
        String n = raw.replaceFirst("-\\d{2}$", "");
        return SovereigntyUtils.isClean(n) ? n : e.eventId();
    }

    /** Hộp [minLon, minLat, maxLon, maxLat]. */
    private static boolean inBox(List<Double> box, double lat, double lon) {
        return box == null || box.size() < 4
                || (lon >= box.get(0) && lat >= box.get(1) && lon <= box.get(2) && lat <= box.get(3));
    }

    private static Double round1(Double v) {
        return v == null ? null : Math.round(v * 10) / 10.0;
    }

    private static void sleep(Duration d) {
        if (d == null || d.isZero() || d.isNegative()) {
            return;
        }
        try {
            Thread.sleep(d.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void markSource(boolean ok) {
        recorder.markSource(WeatherDataSource.gdacs(props.getStorm().getEventListUrl(), Instant.now()), ok);
    }
}
