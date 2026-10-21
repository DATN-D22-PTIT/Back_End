package com.weather.service2.service;

import com.weather.service2.dto.request.RecentLocationRequest;
import com.weather.service2.dto.response.LocationDetailResponse;
import com.weather.service2.dto.response.LocationRef;
import com.weather.service2.dto.response.RecentLocationItem;
import com.weather.service2.dto.response.ResolveLocationResponse;

import java.util.List;
import java.util.Optional;

/** Nghiệp vụ Module 2 liên quan địa điểm: UC2.1 xác định vị trí, UC2.2 tìm kiếm & lịch sử. */
public interface LocationService {

    /** UC2.1: toạ độ -> phường/xã gần nhất (GPS). */
    ResolveLocationResponse resolve(double lat, double lon);

    /** UC2.1: vị trí mặc định của user; rỗng nếu user chưa có (controller trả 204). */
    Optional<ResolveLocationResponse> current(String userId);

    /** UC2.1: chi tiết một địa điểm. */
    LocationDetailResponse detail(String locationId);

    /** UC2.2: autocomplete địa điểm hành chính (không dấu, ưu tiên tiền tố). */
    List<LocationRef> search(String q, Integer limit);

    /** UC2.2: danh sách địa điểm xem gần đây, mới nhất trước (tên địa điểm tra trong một truy vấn). */
    List<RecentLocationItem> recent(String userId);

    /**
     * UC2.2: ghi nhận lượt chọn địa điểm (upsert theo (user, địa điểm), giữ tối đa app.locations.recent-max mục). Lưu riêng từ
     * khóa người dùng gõ ({@code request.query}, tùy chọn) và địa điểm đã chọn (regionCode, placeName).
     */
    void addRecent(String userId, RecentLocationRequest request);

    /** UC2.2: xóa một mục lịch sử. */
    void deleteRecent(String userId, String locationId);
}
