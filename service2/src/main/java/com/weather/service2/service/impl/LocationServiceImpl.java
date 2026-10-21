package com.weather.service2.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service2.cache.GeoCache;
import com.weather.service2.component.AdminLookup;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.CacheNames;
import com.weather.service2.constant.LocationSources;
import com.weather.service2.constant.MatchTypes;
import com.weather.service2.dto.request.RecentLocationRequest;
import com.weather.service2.dto.response.LocationDetailResponse;
import com.weather.service2.dto.response.LocationRef;
import com.weather.service2.dto.response.RecentLocationItem;
import com.weather.service2.dto.response.ResolveLocationResponse;
import com.weather.service2.mapper.LocationMapper;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.model.UserSearchHistory;
import com.weather.service2.repository.AdministrativeBoundaryRepository;
import com.weather.service2.repository.UserPreferenceRepository;
import com.weather.service2.repository.UserSearchHistoryRepository;
import com.weather.service2.service.LocationService;
import com.weather.service2.util.GeoMathUtils;
import com.weather.service2.util.TextUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Cài đặt UC2.1 & UC2.2. */
@Slf4j
@Service
@RequiredArgsConstructor
public class LocationServiceImpl implements LocationService {

    private final AdminLookup adminLookup;
    private final AdministrativeBoundaryRepository boundaryRepository;
    private final UserPreferenceRepository preferenceRepository;
    private final UserSearchHistoryRepository searchHistoryRepository;
    private final LocationMapper mapper;
    private final GeoCache cache;
    private final AppProperties props;

    @Override
    public ResolveLocationResponse resolve(double lat, double lon) {
        if (!GeoMathUtils.validLat(lat) || !GeoMathUtils.validLon(lon)) {
            throw AppException.badRequest("location.coords.invalid");
        }
        // Ngoài lãnh thổ VN -> 422. Không cache các trường hợp này (kết quả đa dạng, mau hết hạn).
        if (!adminLookup.inVietnam(lat, lon)) {
            throw new AppException(HttpStatus.UNPROCESSABLE_ENTITY, "location.outOfSupportedArea");
        }
        String key = "r:" + GeoMathUtils.round(lat, 5) + "," + GeoMathUtils.round(lon, 5);
        Optional<ResolveLocationResponse> cached = cache.getJson(CacheNames.LOCATIONS_RESOLVE, key, ResolveLocationResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        GeoJsonPoint point = new GeoJsonPoint(lon, lat);
        ResolveLocationResponse response = adminLookup.containing(point)
                .map(b -> mapper.toResolve(b, LocationSources.GPS, MatchTypes.CONTAINS))
                .orElseGet(() -> adminLookup
                        .nearestCommune(point, props.getLocations().getNearestMaxMeters())
                        .map(b -> mapper.toResolve(b, LocationSources.GPS, MatchTypes.NEAREST))
                        .orElseThrow(() -> AppException.notFound("location.resolve.notFound")));
        cache.putJson(CacheNames.LOCATIONS_RESOLVE, key, response, props.getLocations().getResolveCacheTtl());
        return response;
    }

    @Override
    public Optional<ResolveLocationResponse> current(String userId) {
        if (userId == null || userId.isBlank()) {
            return Optional.empty();
        }
        return preferenceRepository.findById(userId)
                .map(p -> p.getDefaultRegionCode())
                .filter(code -> code != null && !code.isBlank())
                .flatMap(boundaryRepository::findDetailById)
                .map(b -> mapper.toResolve(b, LocationSources.DEFAULT, null));
    }

    @Override
    public LocationDetailResponse detail(String locationId) {
        return boundaryRepository.findDetailById(locationId)
                .map(mapper::toDetail)
                .orElseThrow(() -> AppException.notFound("location.detail.notFound", locationId));
    }

    @Override
    public List<LocationRef> search(String q, Integer limit) {
        if (q == null || q.trim().length() < props.getLocations().getSearchMinLength()) {
            throw AppException.badRequest("location.search.query.short", props.getLocations().getSearchMinLength());
        }
        if (q.trim().length() > props.getLocations().getSearchMaxLength()) {
            throw AppException.badRequest("location.search.query.long", props.getLocations().getSearchMaxLength());
        }
        int max = props.getLocations().getSearchMaxLimit();
        int size = limit == null ? props.getLocations().getSearchDefaultLimit() : limit;
        if (size < 1 || size > max) {
            throw AppException.badRequest("location.search.limit.invalid", max);
        }
        String normalized = TextUtils.toSearchName(q);
        String key = "s:" + normalized + ":" + size;
        Optional<List<LocationRef>> cached = cache
                .getJson(CacheNames.LOCATIONS_SEARCH, key, LocationRef[].class)
                .map(arr -> List.of(arr));
        if (cached.isPresent()) {
            return cached.get();
        }
        List<LocationRef> result = boundaryRepository.search(normalized, size).stream()
                .map(mapper::toRef)
                .toList();
        cache.putJson(CacheNames.LOCATIONS_SEARCH, key, result, props.getLocations().getSearchCacheTtl());
        return result;
    }

    @Override
    public List<RecentLocationItem> recent(String userId) {
        List<UserSearchHistory> histories = searchHistoryRepository.findRecent(userId, props.getLocations().getRecentMax());
        // Một truy vấn cho mọi địa điểm của danh sách (thay vì một truy vấn mỗi mục).
        Set<String> codes = new LinkedHashSet<>();
        for (UserSearchHistory h : histories) {
            if (h.getRegionCode() != null) {
                codes.add(h.getRegionCode());
            }
        }
        Map<String, AdministrativeBoundary> boundaries = new HashMap<>();
        if (!codes.isEmpty()) {
            for (AdministrativeBoundary b : boundaryRepository.findDetailsByIds(codes)) {
                boundaries.put(b.getId(), b);
            }
        }
        List<RecentLocationItem> items = new ArrayList<>(histories.size());
        for (UserSearchHistory h : histories) {
            items.add(mapper.toRecent(h, h.getRegionCode() == null ? null : boundaries.get(h.getRegionCode())));
        }
        return items;
    }

    @Override
    public void addRecent(String userId, RecentLocationRequest request) {
        AdministrativeBoundary boundary = boundaryRepository.findDetailById(request.locationId())
                .orElseThrow(() -> AppException.notFound("location.detail.notFound", request.locationId()));
        String placeName = boundary.getFullName() != null ? boundary.getFullName() : boundary.getName();
        // Lưu riêng từ khóa người dùng gõ (query) và địa điểm đã chọn (regionCode + placeName). Không gửi query (chọn trên bản
        // đồ / GPS): giữ từ khóa đã lưu trước đó, mục mới thì dùng tên địa điểm (validator yêu cầu query không rỗng).
        String query = request.query() == null || request.query().isBlank() ? null : request.query().trim();
        searchHistoryRepository.upsertRecent(userId, boundary.getId(), query, placeName,
                boundary.getCentroid(), Instant.now());
        searchHistoryRepository.trim(userId, props.getLocations().getRecentMax());
    }

    @Override
    public void deleteRecent(String userId, String locationId) {
        if (!searchHistoryRepository.deleteRecent(userId, locationId)) {
            throw AppException.notFound("location.recent.notFound");
        }
    }
}
