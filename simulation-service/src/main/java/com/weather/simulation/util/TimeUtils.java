package com.weather.simulation.util;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Tiện ích thời gian theo giờ (UTC). */
public final class TimeUtils {

    private TimeUtils() {
    }

    /** Làm tròn xuống đầu giờ. */
    public static Instant hourFloor(Instant t) {
        return t.truncatedTo(ChronoUnit.HOURS);
    }

    /** Các mốc giờ start, start+1h, ..., start+(hours−1)h. */
    public static List<Instant> hourly(Instant start, int hours) {
        List<Instant> out = new ArrayList<>(Math.max(0, hours));
        for (int i = 0; i < hours; i++) {
            out.add(start.plus(Duration.ofHours(i)));
        }
        return out;
    }

    /** Thời điểm sau {@code hours} giờ. */
    public static Instant plusHours(Instant t, long hours) {
        return t.plus(Duration.ofHours(hours));
    }
}
