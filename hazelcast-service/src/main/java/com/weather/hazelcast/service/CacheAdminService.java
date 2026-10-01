package com.weather.hazelcast.service;

import com.weather.hazelcast.dto.response.CacheClearResponse;
import com.weather.hazelcast.dto.response.CacheHealthResponse;
import com.weather.hazelcast.dto.response.MapStatsResponse;

import java.util.List;

/**
 * Đọc trạng thái cụm và thao tác trên các IMap.
 * Không bao giờ đọc value: value do service khác ghi, member có thể không có class để giải tuần tự.
 */
public interface CacheAdminService {

    /** Trạng thái cụm Hazelcast (UP/DOWN) và danh sách member. */
    CacheHealthResponse health();

    /** Các map đã cấu hình cộng với map được service khác tạo động (dùng config default). */
    List<MapStatsResponse> listMaps();

    /** Xóa toàn bộ entry của một map. */
    CacheClearResponse clearMap(String name);

    /** Xóa một key khỏi map. Chỉ hỗ trợ key kiểu String (quy ước chung của các service). */
    CacheClearResponse evictKey(String name, String key);
}
