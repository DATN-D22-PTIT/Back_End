package com.weather.service1.service;

import com.weather.service1.dto.response.UnitDetailResponse;
import com.weather.service1.model.GeoJsonResource;

/**
 * Ranh giới hành chính: GeoJSON nén sẵn (tỉnh, xã theo tỉnh) và chi tiết một đơn vị hành chính
 * (không kèm hình học đầy đủ), đọc từ administrative_boundaries, thiếu trường nào thì bổ sung từ danh mục tĩnh.
 */
public interface BoundaryService {

    /** GeoJSON 34 tỉnh/thành (đơn giản hóa ~5%, giữ hải đảo), dạng gzip kèm ETag. */
    GeoJsonResource provinces();

    /** GeoJSON xã/phường/đặc khu của một tỉnh (đơn giản hóa 10%); tỉnh không tồn tại -> 404 boundary.province.notFound. */
    GeoJsonResource communes(String provinceCode);

    /** Chi tiết đơn vị (tỉnh: 2 chữ số, xã: 5 chữ số), không kèm hình học. Không có -> 404. */
    UnitDetailResponse detail(String code);
}
