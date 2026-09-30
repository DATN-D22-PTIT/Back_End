package com.weather.service1.geo.reverse;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.weather.commons.exception.AppException;
import com.weather.service1.boundary.UnitCatalog;
import com.weather.service1.common.GeoCache;
import com.weather.service1.common.GeoMath;
import com.weather.service1.common.Sovereignty;
import com.weather.service1.common.Times;
import com.weather.service1.config.AppProperties;
import com.weather.service1.geo.external.NominatimClient;
import com.weather.service1.weather.service.WeatherQueryService;
import com.weather.service1.weather.service.WeatherSnapshots;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Reverse geocode: tọa độ -> tỉnh / xã theo dữ liệu của hệ thống (tên hiển thị luôn lấy từ DB/danh mục của mình),
 * địa chỉ cấp đường/POI từ Nominatim (bỏ qua trong vùng đặc khu hoặc ngoài Việt Nam), kèm thời tiết hiện tại.
 * Kết quả địa lý được cache theo tọa độ làm tròn 4 chữ số (Hazelcast "geocode-reverse").
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReverseGeocodeService {

    private static final Duration SHORT_TTL = Duration.ofMinutes(10);
    /** Vùng biển ven bờ: gán cho xã gần nhất trong ~12 hải lý (lãnh hải). */
    private static final double COASTAL_MAX_METERS = 22_000;
    private static final Set<String> VN = Set.of("vn");

    private final AdminLookup lookup;
    private final UnitCatalog catalog;
    private final NominatimClient nominatim;
    private final WeatherQueryService weather;
    private final GeoCache cache;
    private final AppProperties props;

    public ReverseResult reverse(Double lat, Double lon) {
        if (!GeoMath.validLat(lat) || !GeoMath.validLon(lon)) {
            throw AppException.badRequest("Tọa độ không hợp lệ: lat phải trong [-90, 90], lon trong [-180, 180]");
        }
        String key = String.format(Locale.ROOT, "rev:v1:%.4f,%.4f", lat, lon);
        ReverseResult geo = cache.getJson(GeoCache.MAP_REVERSE, key, ReverseResult.class).orElse(null);
        if (geo == null) {
            Resolved resolved = resolve(lat, lon);
            geo = resolved.result();
            cache.putJson(GeoCache.MAP_REVERSE, key, geo, resolved.complete() ? props.getGeo().getReverseCacheTtl() : SHORT_TTL);
        }
        return geo.with(lat, lon, weatherOf(geo));
    }

    private Resolved resolve(double lat, double lon) {
        Optional<AdminLookup.Hit> hit;
        try {
            hit = lookup.locate(lon, lat);
        } catch (RuntimeException e) {
            log.warn("PIP lỗi tại {},{}: {}", lat, lon, e.toString());
            throw new AppException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "Không tra cứu được đơn vị hành chính, vui lòng thử lại sau");
        }
        Optional<NominatimClient.ReverseAddress> addr = Optional.empty();
        boolean addrFetched = false;
        if (hit.isEmpty()) {
            // Có thể là vùng biển ven bờ / vịnh (vd. Vịnh Hạ Long): chỉ gán cho xã gần nhất khi Nominatim xác nhận
            // điểm không thuộc lãnh thổ nước khác (trên biển Nominatim không trả quốc gia).
            Optional<AdminLookup.Hit> coastal = Optional.empty();
            try {
                coastal = lookup.nearestCommune(lon, lat, COASTAL_MAX_METERS);
            } catch (RuntimeException e) {
                log.warn("Tìm xã gần nhất lỗi tại {},{}: {}", lat, lon, e.toString());
            }
            if (coastal.isPresent()) {
                addr = nominatim.reverse(lat, lon);
                addrFetched = true;
                boolean foreign = addr.isEmpty()
                        || (addr.get().countryCode() != null && !VN.contains(addr.get().countryCode()));
                if (foreign) {
                    coastal = Optional.empty();
                }
            }
            if (coastal.isEmpty()) {
                // "Ngoài Việt Nam" chỉ cache ngắn: tránh giữ lâu kết quả sai (Nominatim lỗi, dữ liệu đang cập nhật...).
                return new Resolved(new ReverseResult(lat, lon, false, null, null, null, null,
                        String.format(Locale.ROOT, "%.4f, %.4f", lat, lon), null), false);
            }
            hit = coastal;
        }
        AdminLookup.Hit h = hit.get();
        ProvinceRef province = catalog.province(h.provinceCode()).map(p -> new ProvinceRef(p.code(), p.name())).orElse(null);
        CommuneRef commune = catalog.commune(h.communeCode())
                .map(c -> new CommuneRef(c.code(), c.name(), c.fullName(), c.unitType())).orElse(null);
        if (h.zone() != null) {
            return new Resolved(new ReverseResult(lat, lon, true, h.zone().zone(), province, commune, null,
                    h.zone().communeLabel(), null), true);
        }
        String address = null;
        boolean complete = true;
        if (!addrFetched) {
            addr = nominatim.reverse(lat, lon);
        }
        if (addr.isPresent()) {
            NominatimClient.ReverseAddress a = addr.get();
            String line = a.line();
            if ((a.countryCode() == null || "vn".equals(a.countryCode())) && Sovereignty.isClean(line)) {
                address = line;
            }
        } else {
            complete = false;
        }
        List<String> parts = new ArrayList<>();
        if (address != null) {
            parts.add(address);
        }
        if (commune != null) {
            parts.add(commune.fullName());
        }
        if (province != null) {
            parts.add(catalog.provinceLabel(province.code()));
        }
        return new Resolved(new ReverseResult(lat, lon, true, null, province, commune, address, String.join(", ", parts), null), complete);
    }

    private WeatherBrief weatherOf(ReverseResult geo) {
        if (!geo.insideVietnam()) {
            return null;
        }
        try {
            return weather.forUnit(geo.commune() == null ? null : geo.commune().code(),
                            geo.province() == null ? null : geo.province().code())
                    .filter(e -> e.metrics() != null)
                    .map(ReverseGeocodeService::brief)
                    .orElse(null);
        } catch (RuntimeException e) {
            log.warn("Không lấy được thời tiết cho reverse: {}", e.getMessage());
            return null;
        }
    }

    private static WeatherBrief brief(WeatherSnapshots.Entry e) {
        var m = e.metrics();
        return new WeatherBrief(m.temp(), m.humidity(), m.cloudCover(), m.windSpeed(), m.windDirection(),
                m.precipitation(), m.weatherCode(), Times.iso(e.observedAt()));
    }

    private record Resolved(ReverseResult result, boolean complete) {
    }

    /** Kết quả reverse geocode; specialZone = HOANG_SA | TRUONG_SA | null. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ReverseResult(double lat, double lon, boolean insideVietnam, String specialZone, ProvinceRef province,
                                CommuneRef commune, String address, String displayName, WeatherBrief weather) {

        ReverseResult with(double newLat, double newLon, WeatherBrief newWeather) {
            return new ReverseResult(newLat, newLon, insideVietnam, specialZone, province, commune, address, displayName, newWeather);
        }
    }

    public record ProvinceRef(String code, String name) {
    }

    public record CommuneRef(String code, String name, String fullName, String unitType) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record WeatherBrief(Double temp, Double humidity, Double cloudCover, Double windSpeed, Double windDirection,
                               Double precipitation, Integer weatherCode, String observedAt) {
    }
}
