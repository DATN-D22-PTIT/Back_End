package com.weather.authen.dto.response;

import java.util.List;

/**
 * Một trang dữ liệu: {@code page} đếm từ 0, {@code total} = tổng số bản ghi khớp bộ lọc.
 */
public record PageResponse<T>(
        List<T> items,
        int page,
        int size,
        long total
) {
}
