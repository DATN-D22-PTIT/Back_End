package com.weather.simulation.util;

import com.weather.simulation.config.AppProperties;
import com.weather.simulation.dto.response.PageResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.List;

/** Phân trang chung: page bắt đầu từ 0 (âm -> 0), size mặc định / tối đa theo app.paging. */
public final class PagingUtils {

    private PagingUtils() {
    }

    public static Pageable pageable(Integer page, Integer size, AppProperties.Paging paging) {
        return pageable(page, size, paging, Sort.unsorted());
    }

    public static Pageable pageable(Integer page, Integer size, AppProperties.Paging paging, Sort sort) {
        int p = page == null || page < 0 ? 0 : page;
        int s = size == null || size < 1 ? paging.getDefaultSize() : Math.min(size, paging.getMaxSize());
        return PageRequest.of(p, s, sort);
    }

    public static <T> PageResponse<T> page(List<T> items, Pageable pageable, long total) {
        return new PageResponse<>(items, pageable.getPageNumber(), pageable.getPageSize(), total);
    }
}
