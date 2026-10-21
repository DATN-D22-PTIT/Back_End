package com.weather.service2.support;

import com.weather.service2.util.TimeUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * Số giờ quan trắc mà một lượt nạp ghi được với stub Archive (24 giờ / ngày, từ ngày bắt đầu tới ngày kết thúc hợp lệ của
 * Archive): ngày kết thúc = hôm nay giờ VN, trừ 00:00-07:00 khi Archive chỉ nhận tới ngày UTC (hôm qua giờ VN).
 */
public final class ObservationWindow {

    public static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private ObservationWindow() {
    }

    public static LocalDate today() {
        return LocalDate.now(VN);
    }

    /** Số giờ khi nạp từ ngày {@code from} (giờ VN). */
    public static int hoursFrom(LocalDate from) {
        LocalDate end = TimeUtils.archiveEndDate(today(), Instant.now());
        return (int) (ChronoUnit.DAYS.between(from, end) + 1) * 24;
    }

    /** Số giờ của cửa sổ backfill mặc định (2 ngày trước tới hôm nay). */
    public static int backfillHours() {
        return hoursFrom(today().minusDays(2));
    }
}
