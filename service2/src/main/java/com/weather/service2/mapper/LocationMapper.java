package com.weather.service2.mapper;

import com.weather.service2.dto.response.LocationDetailResponse;
import com.weather.service2.dto.response.LocationRef;
import com.weather.service2.dto.response.RecentLocationItem;
import com.weather.service2.dto.response.ResolveLocationResponse;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.model.UserSearchHistory;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Component;

/** Chuyển model địa điểm (và lịch sử) sang DTO. Thuần: không truy cập DB. */
@Component
public class LocationMapper {

    public ResolveLocationResponse toResolve(AdministrativeBoundary b, String source, String matchedBy) {
        return new ResolveLocationResponse(b.getId(), b.getName(), b.getFullName(), b.getLevel(),
                b.getParentCode(), lat(b), lon(b), source, matchedBy);
    }

    public LocationDetailResponse toDetail(AdministrativeBoundary b) {
        return new LocationDetailResponse(b.getId(), b.getName(), b.getFullName(), b.getLevel(), b.getUnitType(),
                b.getParentCode(), lat(b), lon(b), b.getAreaKm2(), b.getPopulation(), b.getBbox());
    }

    public LocationRef toRef(AdministrativeBoundary b) {
        return new LocationRef(b.getId(), b.getName(), b.getFullName(), b.getLevel(), b.getParentCode(),
                lat(b), lon(b));
    }

    /** Mục lịch sử: ưu tiên tên từ bảng ranh giới; nếu không tìm thấy thì dùng placeName đã lưu. */
    public RecentLocationItem toRecent(UserSearchHistory h, AdministrativeBoundary b) {
        if (b != null) {
            return new RecentLocationItem(b.getId(), b.getName(), b.getFullName(), b.getLevel(), b.getParentCode(),
                    lat(b), lon(b), h.getSearchedAt(), h.getQuery());
        }
        GeoJsonPoint p = h.getLocation();
        return new RecentLocationItem(h.getRegionCode(), h.getPlaceName(), h.getPlaceName(), null, null,
                p == null ? null : p.getY(), p == null ? null : p.getX(), h.getSearchedAt(), h.getQuery());
    }

    private static Double lat(AdministrativeBoundary b) {
        GeoJsonPoint c = b.getCentroid();
        return c == null ? null : c.getY();
    }

    private static Double lon(AdministrativeBoundary b) {
        GeoJsonPoint c = b.getCentroid();
        return c == null ? null : c.getX();
    }
}
