package com.weather.authen.util;

/**
 * Chuẩn hóa tham số phân trang của API danh sách.
 */
public final class PagingUtils {

    private PagingUtils() {
    }

    /** Trang đếm từ 0; số âm → 0. */
    public static int page(int page) {
        return Math.max(0, page);
    }

    /** null → {@code defaultSize}; kẹp về [1, {@code maxSize}]. */
    public static int size(Integer size, int defaultSize, int maxSize) {
        int value = size == null ? defaultSize : size;
        return Math.min(Math.max(1, value), maxSize);
    }
}
