package com.weather.service1.repository;

import com.weather.service1.model.GridPoint;

import java.util.List;

/** Ghi hàng loạt grid_points. */
public interface GridPointRepositoryCustom {

    /** Ghi đè (replace, upsert theo _id) các điểm lưới trong một bulk có thứ tự; lỗi được ném ra. Danh sách phải khác rỗng. */
    void replaceAll(List<GridPoint> points);
}
