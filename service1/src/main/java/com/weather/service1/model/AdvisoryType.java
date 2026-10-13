package com.weather.service1.model;

/**
 * Loại cảnh báo / gợi ý (mã ổn định trả qua API, trường type). Tiêu đề dịch theo khóa i18n
 * {@code advisory.<key>.title} (đối số {0} = peakValue); loại có tiêu đề riêng cho mức DANGER dùng
 * {@code advisory.<key>.danger.title}.
 */
public enum AdvisoryType {
    /** Nắng nóng: nhiệt độ cao nhất ngày >= app.advisory.heat.warning. */
    HEAT("heat", false),
    /** Nắng nóng gay gắt: >= app.advisory.heat.severe. */
    HEAT_SEVERE("heatSevere", false),
    /** Nắng nóng đặc biệt gay gắt: >= app.advisory.heat.extreme. */
    HEAT_EXTREME("heatExtreme", false),
    /** Rét đậm: nhiệt độ trung bình ngày <= app.advisory.cold.warning. */
    COLD("cold", false),
    /** Rét hại: nhiệt độ trung bình ngày <= app.advisory.cold.severe. */
    COLD_SEVERE("coldSevere", false),
    /** Mưa lớn (WARNING) / mưa rất lớn (DANGER) trong 24 giờ trượt. */
    HEAVY_RAIN("heavyRain", true),
    /** Gió mạnh (WARNING) / gió rất mạnh cấp 8 trở lên (DANGER). */
    STRONG_WIND("strongWind", true),
    /** Nồm ẩm. */
    HUMID("humid", false),
    /** Sương mù. */
    FOG("fog", false),
    /** Dông sét: nguy cơ dông của service2 HIGH (WARNING) / VERY_HIGH (DANGER). */
    THUNDERSTORM("thunderstorm", true),
    /** Sương muối / băng giá: nhiệt độ ban đêm &le; app.advisory.frost.temp hoặc có tuyết. */
    FROST("frost", false),
    /** Biển động (tỉnh ven biển, theo điểm ngoài khơi COAST): sóng &ge; app.marine.warning-height (WARNING) / danger-height (DANGER). */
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
