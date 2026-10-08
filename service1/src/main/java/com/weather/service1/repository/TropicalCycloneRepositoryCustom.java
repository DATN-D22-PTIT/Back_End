package com.weather.service1.repository;

import com.weather.service1.model.TropicalCyclone;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** Ghi hàng loạt / cập nhật trạng thái tropical_cyclones. */
public interface TropicalCycloneRepositoryCustom {

    /** Ghi đè (replace, upsert theo _id) các cơn bão trong một bulk có thứ tự; danh sách rỗng thì không gọi DB. */
    void replaceAll(List<TropicalCyclone> storms);

    /**
     * Bão đang active nhưng không còn là sự kiện "iscurrent" của GDACS ({@code currentIds} = id còn theo dõi): $set active = false,
     * affectsVietnam = false, fetchedAt. Trả số bản ghi đã đổi.
     */
    long deactivateExcept(Collection<String> currentIds, Instant fetchedAt);
}
