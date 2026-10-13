package com.weather.service1.util;

import java.util.Arrays;

/** Thống kê đơn giản (hàm tĩnh). */
public final class StatsUtils {

    private StatsUtils() {
    }

    /**
     * Phân vị {@code p} (0..1) của mẫu, nội suy tuyến tính giữa hai thống kê thứ tự (kiểu 7 của Hyndman-Fan, như numpy / Excel
     * PERCENTILE.INC). Mẫu rỗng -> null. Không sửa mảng đầu vào.
     */
    public static Double percentile(double[] values, double p) {
        if (values == null || values.length == 0) {
            return null;
        }
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        double rank = Math.max(0, Math.min(1, p)) * (sorted.length - 1);
        int lower = (int) Math.floor(rank);
        int upper = (int) Math.ceil(rank);
        return sorted[lower] + (sorted[upper] - sorted[lower]) * (rank - lower);
    }
}
