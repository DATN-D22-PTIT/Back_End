package com.weather.service1.model;

/**
 * Loại cảnh báo / gợi ý (mã ổn định trả qua API, trường type). Tiêu đề dịch theo khóa i18n
 * {@code advisory.<key>.title} (đối số {0} = peakValue); loại có tiêu đề riêng cho mức DANGER dùng
 * {@code advisory.<key>.danger.title}.
 */
public enum AdvisoryType {
    /** Nắng nóng: nhiệt độ cao nhất ngày vượt quá app.advisory.heat.threshold (QĐ 18/2021/QĐ-TTg). */
    HEAT("heat", false),
    /** Rét hại: nhiệt độ trung bình ngày dưới app.advisory.cold.threshold (QĐ 18/2021/QĐ-TTg). */
    COLD_SEVERE("coldSevere", false),
    /** Mưa to (WARNING) / mưa rất to (DANGER) trong 24 giờ trượt (QĐ 18/2021/QĐ-TTg). */
    HEAVY_RAIN("heavyRain", true),
    /** Gió mạnh từ cấp 6 Beaufort (WARNING) / từ cấp 8 (DANGER). */
    STRONG_WIND("strongWind", true),
    /** Sương mù: tầm nhìn dưới 1 km (WMO). */
    FOG("fog", false),
    /** Biển động (tỉnh ven biển, theo điểm ngoài khơi COAST): sóng &gt; app.marine.warning-height (WARNING) / danger-height (DANGER), bảng trạng thái biển WMO. */
    ROUGH_SEA("roughSea", true),
    /** Bão / áp thấp nhiệt đới ảnh hưởng (WARNING trong 72 giờ; DANGER khi dự báo cách đất liền / Hoàng Sa / Trường Sa &le; 200 km trong 48 giờ). */
    STORM("storm", true),
    /** Lũ sông: lưu lượng trạm của tỉnh đạt HIGH (&ge; P90, WARNING) / VERY_HIGH (&ge; P98, DANGER) trong 7 ngày tới. */
    FLOOD("flood", true);

    private final String key;
    private final boolean dangerTitle;

    AdvisoryType(String key, boolean dangerTitle) {
        this.key = key;
        this.dangerTitle = dangerTitle;
    }

    /** Khóa i18n của tiêu đề theo mức (đối số {0} = peakValue). */
    public String titleKey(AdvisoryLevel level) {
        return "advisory." + key + (dangerTitle && level == AdvisoryLevel.DANGER ? ".danger" : "") + ".title";
    }
}
