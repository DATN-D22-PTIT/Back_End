package com.weather.service1.util;

/** Tham số phân trang page / size của API danh sách (page từ 0). */
public final class PagingUtils {

    private PagingUtils() {
    }

    /** null hoặc âm -> 0. */
    public static int page(Integer page) {
        return page == null ? 0 : Math.max(0, page);
    }

    /** null -> {@code defaultSize}; kẹp trong [1, {@code maxSize}]. */
    public static int size(Integer size, int defaultSize, int maxSize) {
        int max = Math.max(1, maxSize);
        return Math.min(max, Math.max(1, size == null ? defaultSize : size));
    }
}
