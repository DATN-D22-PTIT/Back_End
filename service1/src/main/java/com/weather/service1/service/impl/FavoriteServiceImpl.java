package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.dto.request.CommuteWindowsRequest;
import com.weather.service1.dto.request.FavoritesRequest;
import com.weather.service1.dto.response.AdvisoryItemResponse;
import com.weather.service1.dto.response.FavoritesResponse;
import com.weather.service1.mapper.UserPreferenceMapper;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.UserPreference;
import com.weather.service1.model.WeatherSnapshotEntry;
import com.weather.service1.repository.UserPreferenceRepository;
import com.weather.service1.service.AdvisoryService;
import com.weather.service1.service.FavoriteService;
import com.weather.service1.service.WeatherSnapshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Địa điểm yêu thích và khung giờ đi làm của người dùng đăng nhập (user_preferences, chỉ $set watchedRegionCodes /
 * commuteWindows / updatedAt). Thời tiết lấy từ ảnh chụp {@link WeatherSnapshotService#regions()}, cảnh báo từ
 * {@link AdvisoryService#activeByRegion()} (cùng cache với /api/v1/map/advisories).
 */
@Service
@RequiredArgsConstructor
public class FavoriteServiceImpl implements FavoriteService {

    private final UserPreferenceRepository preferenceRepository;
    private final AdvisoryService advisoryService;
    private final WeatherSnapshotService snapshots;
    private final UnitCatalog catalog;
    private final UserPreferenceMapper preferenceMapper;
    private final AppProperties props;

    @Override
    public FavoritesResponse get(String userId) {
        return response(preferenceRepository.findFavoritesById(requireUser(userId)).orElse(null));
    }

    @Override
    public FavoritesResponse saveRegions(String userId, FavoritesRequest request) {
        String uid = requireUser(userId);
        Set<String> codes = new LinkedHashSet<>();
        for (String c : request.regionCodes() == null ? List.<String>of() : request.regionCodes()) {
            if (c != null && !c.isBlank()) {
                codes.add(c.trim());
            }
        }
        int max = props.getGeo().getMaxFavorites();
        if (codes.size() > max) {
            throw AppException.badRequest("geo.favorites.tooMany", max);
        }
        for (String c : codes) {
            if (catalog.province(c).isEmpty()) {
                throw AppException.badRequest("geo.favorites.region.invalid", c);
            }
        }
        return response(preferenceRepository.setWatchedRegionCodes(uid, List.copyOf(codes), Instant.now()));
    }

    @Override
    public FavoritesResponse saveCommuteWindows(String userId, CommuteWindowsRequest request) {
        String uid = requireUser(userId);
        List<CommuteWindow> valid = advisoryService.validateWindows(request.windows() == null ? List.of()
                : request.windows().stream().map(w -> w == null ? null : preferenceMapper.toModel(w)).toList());
        return response(preferenceRepository.setCommuteWindows(uid, valid, Instant.now()));
    }

    private FavoritesResponse response(UserPreference pref) {
        List<String> codes = pref == null || pref.getWatchedRegionCodes() == null ? List.of() : pref.getWatchedRegionCodes();
        Map<String, WeatherSnapshotEntry> weather = codes.isEmpty() ? Map.of() : snapshots.regions().values();
        Map<String, List<AdvisoryItemResponse>> advisories = codes.isEmpty() ? Map.of() : advisoryService.activeByRegion();
        List<FavoritesResponse.Region> regions = codes.stream()
                .map(catalog::province).flatMap(Optional::stream)
                .map(p -> preferenceMapper.toRegion(p.code(), p.name(), weather.get(p.code()),
                        advisories.getOrDefault(p.code(), List.of())))
                .toList();
        List<CommuteWindow> windows = pref != null && pref.getCommuteWindows() != null && !pref.getCommuteWindows().isEmpty()
                ? pref.getCommuteWindows() : advisoryService.defaultWindows();
        return preferenceMapper.toResponse(regions, windows);
    }

    /** userId (X-User-Id do gateway gắn khi access token hợp lệ); thiếu -> 401. */
    private static String requireUser(String userId) {
        String uid = userId == null ? "" : userId.trim();
        if (uid.isEmpty()) {
            throw AppException.unauthorized("error.unauthorized");
        }
        return uid;
    }
}
