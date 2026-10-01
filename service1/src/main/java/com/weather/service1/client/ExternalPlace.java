package com.weather.service1.client;

import java.util.List;

/**
 * Địa điểm thô từ Photon / Nominatim (chưa qua kiểm tra chủ quyền, chưa gắn tên hành chính của hệ thống).
 *
 * @param source      PHOTON | NOMINATIM ({@link com.weather.service1.constant.SearchCodes})
 * @param kind        POI hoặc ADDRESS
 * @param countryCode mã quốc gia viết thường (vd. "vn"), null nếu nguồn không trả
 * @param bbox        [minLon, minLat, maxLon, maxLat] hoặc null
 * @param admin       true nếu là ranh giới / đơn vị hành chính của nguồn (hệ thống dùng dữ liệu riêng nên bỏ qua)
 */
public record ExternalPlace(String source, String id, String kind, String name, String address, String countryCode,
                            double lat, double lon, List<Double> bbox, boolean admin) {
}
