package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.commons.i18n.Messages;
import com.weather.service1.cache.GeoCache;
import com.weather.service1.client.AirQualityClient;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.CacheNames;
import com.weather.service1.constant.WeatherSources;
import com.weather.service1.dto.response.AirQualityResponse;
import com.weather.service1.exception.OpenMeteoException;
import com.weather.service1.mapper.AirQualityMapper;
import com.weather.service1.model.AirQualityLevel;
import com.weather.service1.model.AirQualityPoint;
import com.weather.service1.model.AirQualitySeries;
import com.weather.service1.service.AirQualityService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chất lượng không khí của tỉnh: chuỗi theo giờ của {@link AirQualityClient} tại tâm tỉnh ({@link UnitCatalog}) cache qua
 * {@link GeoCache} (Hazelcast air-quality, khóa = mã tỉnh, TTL app.air-quality.stale-ttl; còn mới khi fetchedAt chưa quá
 * app.air-quality.cache-ttl). Hết hạn thì một luồng gọi Open-Meteo cho mỗi tỉnh (request đồng thời chờ rồi dùng kết quả đó);
 * lỗi thì trả bản cũ (stale) và chỉ thử lại sau app.air-quality.retry-after-failure, không có bản cũ -> 503.
 */
@Slf4j
@Service
public class AirQualityServiceImpl implements AirQualityService {

    private final AirQualityClient client;
    private final AirQualityMapper mapper;
    private final UnitCatalog catalog;
    private final GeoCache cache;
    private final Messages messages;
    private final AppProperties.AirQualityProps props;
    private final ZoneId zone;
    private final Map<String, Object> fetchLocks = new ConcurrentHashMap<>();
    private final Map<String, Long> retryAt = new ConcurrentHashMap<>();

    public AirQualityServiceImpl(AirQualityClient client, AirQualityMapper mapper, UnitCatalog catalog, GeoCache cache,
                                 Messages messages, AppProperties props) {
        this.client = client;
        this.mapper = mapper;
        this.catalog = catalog;
        this.cache = cache;
        this.messages = messages;
        this.props = props.getAirQuality();
        this.zone = ZoneId.of(props.getWeather().getTimezone());
    }

    @Override
    public AirQualityResponse region(String regionCode, Integer hours) {
        String code = regionCode == null ? "" : regionCode.trim();
        UnitCatalog.ProvinceInfo p = catalog.province(code)
                .orElseThrow(() -> AppException.notFound("boundary.province.notFound", code));
        int maxHours = Math.max(1, props.getMaxHours());
        int count = Math.min(maxHours, Math.max(1, hours == null ? props.getDefaultHours() : hours));

        Loaded loaded = load(p);
        AirQualitySeries s = loaded.series();
        Instant hourStart = ZonedDateTime.now(zone).truncatedTo(ChronoUnit.HOURS).toInstant();
        AirQualityPoint now = currentPoint(s.points(), hourStart);
        AirQualityResponse.Current current = null;
        if (now != null) {
            AirQualityLevel level = level(now.aqi());
            current = mapper.toCurrent(now, level, level == null ? null : messages.get(level.labelKey()));
        }
        List<AirQualityResponse.Hour> hourly = s.points().stream()
                .filter(pt -> !pt.time().isBefore(hourStart))
                .limit(count)
                .map(pt -> mapper.toHour(pt, level(pt.aqi())))
                .toList();
        return mapper.toResponse(p.code(), p.name(), s.fetchedAt(), WeatherSources.OPEN_METEO_CAMS_LABEL, loaded.stale(),
                current, hourly);
    }

    /** Chuỗi còn mới trong cache, không thì gọi Open-Meteo; lỗi -> bản cũ (stale) hoặc 503 airQuality.unavailable. */
    private Loaded load(UnitCatalog.ProvinceInfo p) {
        String code = p.code();
        AirQualitySeries cached = cachedSeries(code);
        if (fresh(cached)) {
            return new Loaded(cached, false);
        }
        synchronized (fetchLocks.computeIfAbsent(code, k -> new Object())) {
            AirQualitySeries again = cachedSeries(code);
            if (fresh(again)) {
                return new Loaded(again, false);
            }
            AirQualitySeries previous = newest(again, cached);
            if (System.currentTimeMillis() >= retryAt.getOrDefault(code, 0L)) {
                try {
                    AirQualitySeries fetched = fetch(p);
                    cache.putJson(CacheNames.AIR_QUALITY, code, fetched, props.getStaleTtl());
                    retryAt.remove(code);
                    return new Loaded(fetched, false);
                } catch (RuntimeException e) {
                    retryAt.put(code, System.currentTimeMillis() + props.getRetryAfterFailure().toMillis());
                    log.warn("Không lấy được chất lượng không khí của {} từ Open-Meteo ({}): {}", code,
                            previous == null ? "không có bản cũ" : "dùng bản lấy lúc " + previous.fetchedAt(), e.getMessage());
                }
            }
            if (previous != null) {
                return new Loaded(previous, true);
            }
        }
        throw AppException.serviceUnavailable("airQuality.unavailable");
    }

    /** max-hours + 1 giờ từ giờ hiện tại (bản cache vẫn đủ giờ khi sang giờ mới), bỏ các giờ không có dữ liệu. */
    private AirQualitySeries fetch(UnitCatalog.ProvinceInfo p) {
        AirQualityClient.AirQualityForecast f = client.hourly(p.lat(), p.lon(), Math.max(1, props.getMaxHours()) + 1);
        List<AirQualityPoint> points = f.hours().stream()
                .map(mapper::toPoint)
                .filter(AirQualityPoint::hasData)
                .sorted(Comparator.comparing(AirQualityPoint::time))
                .toList();
        if (points.isEmpty()) {
            throw new OpenMeteoException("Open-Meteo Air Quality không có giờ nào có dữ liệu cho " + p.code(), null);
        }
        return new AirQualitySeries(p.code(), Instant.now().truncatedTo(ChronoUnit.SECONDS), points);
    }

    private AirQualitySeries cachedSeries(String code) {
        return cache.getJson(CacheNames.AIR_QUALITY, code, AirQualitySeries.class)
                .filter(s -> s.fetchedAt() != null && !s.points().isEmpty())
                .orElse(null);
    }

    private boolean fresh(AirQualitySeries s) {
        return s != null && s.fetchedAt().plus(props.getCacheTtl()).isAfter(Instant.now());
    }

    /** Mốc của giờ hiện tại (mốc muộn nhất không sau {@code hourStart}); chuỗi chỉ có giờ tương lai -> mốc đầu tiên. */
    private static AirQualityPoint currentPoint(List<AirQualityPoint> points, Instant hourStart) {
        AirQualityPoint current = null;
        for (AirQualityPoint pt : points) {
            if (pt.time().isAfter(hourStart)) {
                break;
            }
            current = pt;
        }
        return current != null || points.isEmpty() ? current : points.get(0);
    }

    /** Mức theo ngưỡng app.air-quality.levels.* (cận trên tính cả cận); aqi null -> null. */
    private AirQualityLevel level(Integer aqi) {
        if (aqi == null) {
            return null;
        }
        AppProperties.AqiLevels t = props.getLevels();
        if (aqi <= t.getGood()) {
            return AirQualityLevel.GOOD;
        }
        if (aqi <= t.getModerate()) {
            return AirQualityLevel.MODERATE;
        }
        if (aqi <= t.getUnhealthySensitive()) {
            return AirQualityLevel.UNHEALTHY_SENSITIVE;
        }
        if (aqi <= t.getUnhealthy()) {
            return AirQualityLevel.UNHEALTHY;
        }
        if (aqi <= t.getVeryUnhealthy()) {
            return AirQualityLevel.VERY_UNHEALTHY;
        }
        return AirQualityLevel.HAZARDOUS;
    }

    private static AirQualitySeries newest(AirQualitySeries a, AirQualitySeries b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.fetchedAt().isAfter(b.fetchedAt()) ? a : b;
    }

    /** Chuỗi dùng cho response; stale = Open-Meteo lỗi, đang dùng bản cũ. */
    private record Loaded(AirQualitySeries series, boolean stale) {
    }
}
