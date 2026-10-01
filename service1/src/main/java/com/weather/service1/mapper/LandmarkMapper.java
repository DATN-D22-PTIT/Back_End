package com.weather.service1.mapper;

import com.fasterxml.jackson.databind.JsonNode;
import com.weather.service1.constant.SearchCodes;
import com.weather.service1.dto.response.SearchResponse;
import com.weather.service1.model.Landmark;
import com.weather.service1.util.TextUtils;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Chuyển đổi địa danh: một mục của classpath:geo/landmarks.json -> {@link Landmark} (collection landmarks),
 * {@link Landmark} -> mục tìm kiếm nội bộ. Dùng chung cho seeder và chỉ mục tìm kiếm để hai nơi đọc file giống nhau.
 */
@Component
public class LandmarkMapper {

    /** Mục JSON nguồn -> bản ghi landmarks ({@code source} / {@code updatedAt} có thể null khi chỉ dùng trong bộ nhớ). */
    public Landmark toModel(JsonNode l, String source, Instant updatedAt) {
        return Landmark.builder()
                .id(l.path("id").asText())
                .name(l.path("name").asText())
                .searchName(TextUtils.toSearchName(l.path("name").asText()))
                .category(l.path("category").asText())
                .description(l.path("description").asText(null))
                .location(new GeoJsonPoint(l.path("lon").asDouble(), l.path("lat").asDouble()))
                .provinceCode(l.path("provinceCode").asText(null))
                .provinceName(l.path("provinceName").asText(null))
                .communeCode(l.path("communeCode").asText(null))
                .coordSource(l.path("coordSource").asText(null))
                .source(source)
                .updatedAt(updatedAt)
                .build();
    }

    /** Mục tìm kiếm nội bộ của địa danh; {@code subtitle} = "nhóm · xã, tỉnh" do phía gọi dựng. */
    public SearchResponse.Item toSearchItem(Landmark l, String subtitle) {
        return new SearchResponse.Item("landmark:" + l.getId(), SearchCodes.TYPE_LANDMARK, l.getName(), subtitle,
                l.getLocation().getY(), l.getLocation().getX(), null, l.getProvinceCode(), l.getCommuneCode(),
                SearchCodes.SOURCE_LOCAL);
    }
}
