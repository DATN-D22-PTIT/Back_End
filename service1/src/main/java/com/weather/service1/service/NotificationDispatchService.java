package com.weather.service1.service;

/**
 * Sinh thông báo từ dữ liệu của service1 (job, không gọi authen-service): người nhận là mọi userId có user_preferences hoặc
 * user_location_contexts (đã đăng nhập) và có vùng quan tâm. Vị trí mặc định = user_preferences.defaultRegionCode, không có thì
 * vị trí gần nhất (user_location_contexts.regionCode), không có nữa thì địa điểm yêu thích đầu tiên. Vùng quan tâm: scope
 * FAVORITES = các tỉnh yêu thích + vị trí mặc định, DEFAULT = chỉ vị trí mặc định. Chống trùng: sự kiện theo dedupeKey (unique),
 * thông báo của người dùng theo (userId, eventId) (unique) nên chạy lại không tạo trùng. Tắt tổng / tắt loại / giờ yên lặng (trừ
 * DANGER) thì không tạo (lượt sau ngoài giờ yên lặng sẽ tạo nếu còn hiệu lực). Bật / tắt bằng app.notification.dispatch-enabled.
 */
public interface NotificationDispatchService {

    /**
     * Sau mỗi lượt làm mới cảnh báo: mỗi cảnh báo đang / sắp hiệu lực (bắt đầu trong app.notification.advisory-lead, level &ge;
     * minLevel) ở vùng quan tâm -> SEVERE_WEATHER / TEMPERATURE_ALERT (một sự kiện mỗi loại cảnh báo / tỉnh / ngày bắt đầu /
     * mức; đã có mức cao hơn thì không báo mức thấp hơn); khung giờ đi làm của người dùng bắt đầu trong app.notification.rain-lead
     * có kết luận RAIN ở vị trí mặc định -> RAIN_ALERT (một thông báo mỗi khung mỗi ngày). Không ném lỗi; trả số thông báo mới.
     */
    int dispatchAdvisories();

    /**
     * Bản tin sáng (app.notification.daily-summary-cron) cho người bật DAILY_SUMMARY: nhiệt độ thấp / cao, khả năng mưa, lượng
     * mưa, cảnh báo nổi bật hôm nay của vị trí mặc định (dự báo service2). Một sự kiện mỗi tỉnh mỗi ngày. Không ném lỗi; trả số
     * thông báo mới.
     */
    int dispatchDailySummaries();
}
