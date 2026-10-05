package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.cache.GeoCache;
import com.weather.service1.client.NominatimClient;
import com.weather.service1.component.AdminLookup;
import com.weather.service1.component.ForeignCoast;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.CacheNames;
import com.weather.service1.dto.response.ReverseGeocodeResponse;
import com.weather.service1.mapper.AdministrativeBoundaryMapper;
import com.weather.service1.mapper.WeatherSnapshotMapper;
import com.weather.service1.service.ReverseGeocodeService;
import com.weather.service1.service.WeatherQueryService;
import com.weather.service1.util.GeoMathUtils;
import com.weather.service1.util.SovereigntyUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Reverse geocode: tọa độ -> tỉnh / xã theo dữ liệu của hệ thống (tên hiển thị luôn lấy từ DB/danh mục của mình),
 * địa chỉ cấp đường/POI từ Nominatim (bỏ qua trong vùng đặc khu hoặc ngoài Việt Nam), kèm thời tiết hiện tại.
 * Kết quả địa lý được cache theo tọa độ làm tròn 4 chữ số (Hazelcast "geocode-reverse"): app.geo.reverse-cache-ttl,
 * kết quả chưa đầy đủ / "ngoài Việt Nam" chỉ app.geo.reverse-short-cache-ttl.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReverseGeocodeServiceImpl implements ReverseGeocodeService {

    private static final Set<String> VN = Set.of("vn");

    private final AdminLookup lookup;
    private final ForeignCoast foreignCoast;
    private final UnitCatalog catalog;
    private final NominatimClient nominatim;
    private final WeatherQueryService weather;
    private final GeoCache cache;
    private final AppProperties props;
    private final AdministrativeBoundaryMapper boundaryMapper;
    private final WeatherSnapshotMapper snapshotMapper;

    @Override
    public ReverseGeocodeResponse reverse(Double lat, Double lon) {
        if (!GeoMathUtils.validLat(lat) || !GeoMathUtils.validLon(lon)) {
            throw AppException.badRequest("geo.coords.invalid");
        }
        // v2: điểm biển gần bờ nước ngoài không còn gán cho xã Việt Nam (bỏ qua kết quả cache theo logic cũ).
        String key = String.format(Locale.ROOT, "rev:v2:%.4f,%.4f", lat, lon);
        ReverseGeocodeResponse geo = cache.getJson(CacheNames.GEOCODE_REVERSE, key, ReverseGeocodeResponse.class).orElse(null);
        if (geo == null) {
            Resolved resolved = resolve(lat, lon);
            geo = resolved.result();
            cache.putJson(CacheNames.GEOCODE_REVERSE, key, geo,
                    resolved.complete() ? props.getGeo().getReverseCacheTtl() : props.getGeo().getReverseShortCacheTtl());
        }
        return geo.with(lat, lon, weatherOf(geo));
    }

    private Resolved resolve(double lat, double lon) {
        Optional<AdminLookup.Hit> hit;
        try {
            hit = lookup.locate(lon, lat);
        } catch (RuntimeException e) {
            log.warn("PIP lỗi tại {},{}: {}", lat, lon, e.toString());
            throw AppException.serviceUnavailable("geo.reverse.unavailable");
        }
        Optional<NominatimClient.ReverseAddress> addr = Optional.empty();
        boolean addrFetched = false;
        if (hit.isEmpty()) {
            // Có thể là vùng biển ven bờ / vịnh (vd. Vịnh Hạ Long): gán cho xã gần nhất trong app.geo.coastal-max-meters
            // (~12 hải lý, lãnh hải) khi đồng thời:
            //  1. điểm gần xã Việt Nam hơn đất liền nước láng giềng (nguyên tắc đường cách đều / trung tuyến, UNCLOS điều 15;
            //     đất nước ngoài lấy từ dải bờ biển đóng gói ForeignCoast) — vd. biển sát Kep (Campuchia) ngoài khơi Hà Tiên,
            //     biển sát Đông Hưng / Phòng Thành (Trung Quốc) phía đông Móng Cái thì không thuộc Việt Nam;
            //  2. Nominatim không cho biết điểm thuộc nước khác (trên biển Nominatim không trả quốc gia).
            Optional<AdminLookup.Hit> coastal = Optional.empty();
            try {
                coastal = lookup.nearestCommune(lon, lat, props.getGeo().getCoastalMaxMeters())
                        .filter(near -> !closerToForeignLand(lat, lon, near))
                        .map(AdminLookup.Nearby::hit);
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
                return new Resolved(new ReverseGeocodeResponse(lat, lon, false, null, null, null, null,
                        String.format(Locale.ROOT, "%.4f, %.4f", lat, lon), null), false);
            }
            hit = coastal;
        }
        AdminLookup.Hit h = hit.get();
        ReverseGeocodeResponse.ProvinceRef province = catalog.province(h.provinceCode()).map(boundaryMapper::toProvinceRef).orElse(null);
        ReverseGeocodeResponse.CommuneRef commune = catalog.commune(h.communeCode()).map(boundaryMapper::toCommuneRef).orElse(null);
        if (h.zone() != null) {
            return new Resolved(new ReverseGeocodeResponse(lat, lon, true, h.zone().zone(), province, commune, null,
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
            if ((a.countryCode() == null || "vn".equals(a.countryCode())) && SovereigntyUtils.isClean(line)) {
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
        return new Resolved(new ReverseGeocodeResponse(lat, lon, true, null, province, commune, address, String.join(", ", parts), null), complete);
    }

    /** Đất liền nước láng giềng gần điểm hơn ranh giới xã Việt Nam gần nhất (bằng nhau thì tính là Việt Nam). */
    private boolean closerToForeignLand(double lat, double lon, AdminLookup.Nearby near) {
        Optional<ForeignCoast.Nearest> foreign = foreignCoast.nearestWithin(lon, lat, near.distanceMeters());
        foreign.ifPresent(f -> log.debug("Điểm biển {},{} gần đất {} ({} m) hơn xã {} ({} m): ngoài Việt Nam",
                lat, lon, f.countryCode(), Math.round(f.distanceMeters()), near.hit().communeCode(), Math.round(near.distanceMeters())));
        return foreign.isPresent();
    }

    private ReverseGeocodeResponse.WeatherBrief weatherOf(ReverseGeocodeResponse geo) {
        if (!geo.insideVietnam()) {
            return null;
        }
        try {
            return weather.forUnit(geo.commune() == null ? null : geo.commune().code(),
                            geo.province() == null ? null : geo.province().code())
                    .filter(e -> e.metrics() != null)
                    .map(snapshotMapper::toWeatherBrief)
                    .orElse(null);
        } catch (RuntimeException e) {
            log.warn("Không lấy được thời tiết cho reverse: {}", e.getMessage());
            return null;
        }
    }

    private record Resolved(ReverseGeocodeResponse result, boolean complete) {
    }
}
