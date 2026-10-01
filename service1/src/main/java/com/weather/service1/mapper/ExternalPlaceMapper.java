package com.weather.service1.mapper;

import com.weather.service1.client.ExternalPlace;
import com.weather.service1.dto.response.SearchResponse;
import org.springframework.stereotype.Component;

/** Chuyển địa điểm thô của Photon / Nominatim ({@link ExternalPlace}) -> mục tìm kiếm, gắn tên hành chính của hệ thống. */
@Component
public class ExternalPlaceMapper {

    /**
     * {@code subtitle}, {@code provinceCode}, {@code communeCode} lấy theo đơn vị hành chính của hệ thống chứa điểm
     * (phía gọi đã kiểm tra chủ quyền và tra PIP).
     */
    public SearchResponse.Item toSearchItem(ExternalPlace p, String subtitle, String provinceCode, String communeCode) {
        return new SearchResponse.Item(p.id(), p.kind(), p.name(), subtitle, p.lat(), p.lon(), p.bbox(),
                provinceCode, communeCode, p.source());
    }
}
