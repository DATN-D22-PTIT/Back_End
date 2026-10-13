package com.weather.authen.constant;

import java.time.ZoneId;

/** Múi giờ dùng khi diễn giải ngày không kèm giờ (vd. bộ lọc from / to của nhật ký). */
public final class TimeZones {

    public static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

    private TimeZones() {
    }
}
