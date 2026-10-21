package com.weather.simulation.dto.response;

import java.util.List;

/** Một trang kết quả: page bắt đầu từ 0, size = kích thước trang, total = tổng số phần tử. */
public record PageResponse<T>(List<T> items, int page, int size, long total) {
}
