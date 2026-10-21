package com.weather.simulation.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Thống kê sai số (MAE, RMSE, bias) cho đánh giá mô phỏng. */
public final class StatsUtils {

    /** Số chữ số thập phân giữ lại khi trả kết quả. */
    private static final int SCALE = 4;

    private StatsUtils() {
    }

    /** Trung bình |e|; danh sách rỗng -> null. */
    public static Double mae(List<Double> errors) {
        if (errors.isEmpty()) {
            return null;
        }
        return round(errors.stream().mapToDouble(Math::abs).average().orElse(0));
    }

    /** Căn bậc hai trung bình e²; danh sách rỗng -> null. */
    public static Double rmse(List<Double> errors) {
        if (errors.isEmpty()) {
            return null;
        }
        return round(Math.sqrt(errors.stream().mapToDouble(e -> e * e).average().orElse(0)));
    }

    /** Trung bình e (dương = dự đoán cao hơn thực tế); danh sách rỗng -> null. */
    public static Double bias(List<Double> errors) {
        if (errors.isEmpty()) {
            return null;
        }
        return round(errors.stream().mapToDouble(Double::doubleValue).average().orElse(0));
    }

    public static Double round(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return null;
        }
        return BigDecimal.valueOf(v).setScale(SCALE, RoundingMode.HALF_UP).doubleValue();
    }
}
