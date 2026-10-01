package com.weather.service1.service;

import com.weather.service1.model.GridPoint;

import java.util.List;
import java.util.Optional;

/**
 * Lưới điểm thời tiết: điểm cách đều {@code app.weather.grid-spacing} độ nằm trên đất liền Việt Nam
 * (theo ranh giới tỉnh PIP) + 2 điểm biển cho Hoàng Sa / Trường Sa. Mỗi xã được gán sẵn điểm lưới gần tâm xã nhất
 * (đặc khu Hoàng Sa / Trường Sa dùng điểm biển của mình).
 */
public interface GridService {

    /** Toàn bộ điểm lưới (đất liền + biển). */
    List<GridPoint> points();

    /** Điểm lưới theo id ("lat,lon"). */
    Optional<GridPoint> point(String id);

    /** Điểm lưới đã gán cho xã. */
    Optional<String> gridOf(String communeCode);

    /** Ghi grid_points (_id = "lat,lon"), idempotent. */
    void persist();
}
