package com.weather.service1.repository;

import com.weather.service1.model.Landmark;
import com.weather.service1.repository.support.BulkResult;

import java.util.List;

/** Ghi hàng loạt landmarks. */
public interface LandmarkRepositoryCustom {

    /** Ghi đè (replace, upsert theo _id) toàn bộ địa danh, bulk không thứ tự: bản ghi lỗi chỉ được ghi nhận. */
    BulkResult replaceAll(List<Landmark> landmarks);
}
