package com.weather.service1.model;

/** Đối tượng nhận của một sự kiện thông báo (notification_events.audience). */
public enum NotificationAudience {
    /** Mọi người dùng (thông báo hệ thống): user_notifications được tạo lười khi người dùng lấy danh sách / đếm. */
    ALL,
    /** Người dùng quan tâm tới tỉnh regionCode: user_notifications được tạo khi sinh thông báo. */
    REGION
}
