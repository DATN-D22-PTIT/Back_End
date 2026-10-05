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
    FOG("fog", false);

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
