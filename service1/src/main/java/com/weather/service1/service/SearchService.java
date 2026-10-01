package com.weather.service1.service;

import com.weather.service1.dto.response.SearchResponse;

/**
 * Tìm kiếm địa điểm: kết quả nội bộ (tỉnh, xã, địa danh) trước, sau đó bổ sung từ Photon (gợi ý) hoặc Nominatim (tìm đầy đủ).
 * Kết quả ngoài luôn qua kiểm tra chủ quyền: bỏ kết quả không thuộc VN / có tên chữ Hán hoặc tên gọi nước ngoài,
 * kết quả nằm trong vùng Hoàng Sa / Trường Sa được thay bằng đặc khu của hệ thống; phụ đề lấy theo tên xã/tỉnh của hệ thống.
 * Chuỗi ngắn hơn app.geo.min-query-length -> danh sách rỗng; limit null -> mặc định app.geo.*-default-limit,
 * giới hạn trong [1, app.geo.max-limit].
 */
public interface SearchService {

    /**
     * Gợi ý khi gõ: nội bộ + Photon (không gọi Nominatim). source: null / rỗng / "all" -> nội bộ + Photon;
     * "local" -> chỉ chỉ mục nội bộ (vài ms, không cache, không gọi nguồn ngoài) để giao diện hiện kết quả ngay rồi mới
     * bổ sung kết quả Photon; giá trị khác -> 400 geo.source.invalid.
     */
    SearchResponse suggest(String q, Integer limit, Double lat, Double lon, String source);

    /** Tìm đầy đủ (khi người dùng nhấn Enter): nội bộ + Nominatim (1 req/s), Nominatim không dùng được thì Photon. Cache 7 ngày. */
    SearchResponse search(String q, Integer limit);
}
