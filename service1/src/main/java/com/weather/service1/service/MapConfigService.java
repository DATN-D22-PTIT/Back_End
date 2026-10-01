package com.weather.service1.service;

import com.weather.service1.dto.response.MapConfigResponse;

/**
 * Cấu hình bản đồ cho frontend: basemap, khung nhìn, lớp thời tiết, radar, nhãn chủ quyền, ghi công dữ liệu.
 * Nhãn hiển thị (tên lớp, nhãn chủ quyền, ghi công) được dịch theo Accept-Language; không cache kết quả đã dịch.
 */
public interface MapConfigService {

    /** Cấu hình bản đồ đầy đủ theo ngôn ngữ của request hiện tại. */
    MapConfigResponse config();
}
