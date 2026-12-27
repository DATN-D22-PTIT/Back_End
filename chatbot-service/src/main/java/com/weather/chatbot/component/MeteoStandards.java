package com.weather.chatbot.component;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Phân loại số liệu dự báo theo các tiêu chuẩn / văn bản chính thức. KHÔNG có ngưỡng nào ở đây do nhóm tự đặt: mỗi ngưỡng
 * trích đúng một văn bản (xem docs/tieu-chuan-khi-tuong.md, có nguyên văn và mức kiểm chứng). Không có tiêu chuẩn cho một
 * đại lượng (độ ẩm, "nóng / lạnh / dễ chịu", trang phục, mang ô...) thì chatbot không đánh giá đại lượng đó.
 *
 * <p>Số liệu đầu vào là dự báo của mô hình (Open-Meteo), không phải quan trắc hay bản tin chính thức của cơ quan khí tượng.
 */
@Component
public class MeteoStandards {

    static final String QD18 = "Quyết định 18/2021/QĐ-TTg ngày 22/04/2021";
    static final String WHO_UV = "WHO/WMO/UNEP/ICNIRP, Global Solar UV Index: A Practical Guide (2002)";
    static final String BEAUFORT = "thang Beaufort theo Met Office (Anh)";

    /** Cận dưới (hải lý/giờ, số nguyên) của cấp Beaufort 0..12 theo bảng của Met Office. */
    private static final int[] BEAUFORT_LOWER_KNOTS = {0, 1, 4, 7, 11, 17, 22, 28, 34, 41, 48, 56, 64};
    /** 1 hải lý/giờ = 1852 m / 3600 s (định nghĩa của hải lý). */
    private static final double SECONDS_PER_HOUR = 3600.0;
    private static final double METERS_PER_NAUTICAL_MILE = 1852.0;

    /** Một kết luận phân loại: khóa i18n + tham số cho câu mẫu, và bảng số liệu (kèm nguồn) cho LLM. */
    public record Finding(String key, Object[] args, Map<String, Object> fact) {
    }

    /** Các tiêu chí theo ngưỡng của QĐ 18/2021: nắng nóng, rét hại, mưa to / rất to. Giá trị null thì bỏ qua. */
    public List<Finding> thresholds(Double tempMax, Double tempMean, Double rainSum) {
        List<Finding> out = new ArrayList<>();
        // Điều 5 khoản 21: "Nắng nóng là hiện tượng thời tiết khi nhiệt độ không khí cao nhất trong ngày vượt quá 35°C."
        if (tempMax != null && tempMax > 35) {
            out.add(new Finding("chat.std.heat", new Object[]{tempMax}, fact("nắng nóng",
                    "nhiệt độ không khí cao nhất trong ngày vượt quá 35°C", QD18 + ", Điều 5 khoản 21", "nhiệt độ cao nhất dự báo", tempMax)));
        }
        // Điều 5 khoản 18: "Rét hại là hiện tượng thời tiết khi nhiệt độ không khí trung bình ngày xuống dưới 13°C."
        if (tempMean != null && tempMean < 13) {
            out.add(new Finding("chat.std.coldSpell", new Object[]{tempMean}, fact("rét hại",
                    "nhiệt độ không khí trung bình ngày xuống dưới 13°C", QD18 + ", Điều 5 khoản 18", "nhiệt độ trung bình ngày dự báo", tempMean)));
        }
        // Điều 5 khoản 17: mưa lớn là trên 50 mm/24 giờ; trên 50 đến 100 mm là mưa to; trên 100 mm là mưa rất to.
        if (rainSum != null && rainSum > 100) {
            out.add(new Finding("chat.std.rain.veryHeavy", new Object[]{rainSum}, rainFact("mưa rất to",
                    "tổng lượng mưa trên 100 mm trong 24 giờ", rainSum)));
        } else if (rainSum != null && rainSum > 50) {
            out.add(new Finding("chat.std.rain.heavy", new Object[]{rainSum}, rainFact("mưa to",
                    "tổng lượng mưa từ trên 50 mm đến 100 mm trong 24 giờ", rainSum)));
        }
        return out;
    }

    /**
     * Người dùng hỏi "lạnh / rét" hoặc "nóng" mà ngày đó chưa đạt tiêu chí rét hại / nắng nóng của QĐ 18/2021: nói rõ là chưa
     * đạt (đạt rồi thì {@link #thresholds} đã có dòng riêng). cold = câu hỏi về lạnh / rét, heat = về nóng.
     */
    public List<Finding> notMet(boolean cold, boolean heat, Double tempMax, Double tempMean) {
        List<Finding> out = new ArrayList<>();
        if (cold && tempMean != null && tempMean >= 13) {
            out.add(new Finding("chat.std.coldSpell.notMet", new Object[]{tempMean}, notMetFact("rét hại",
                    "nhiệt độ không khí trung bình ngày xuống dưới 13°C", QD18 + ", Điều 5 khoản 18", "nhiệt độ trung bình ngày dự báo", tempMean)));
        }
        if (heat && tempMax != null && tempMax <= 35) {
            out.add(new Finding("chat.std.heat.notMet", new Object[]{tempMax}, notMetFact("nắng nóng",
                    "nhiệt độ không khí cao nhất trong ngày vượt quá 35°C", QD18 + ", Điều 5 khoản 21", "nhiệt độ cao nhất dự báo", tempMax)));
        }
        return out;
    }

    /** Chỉ số UV (WHO) và cấp gió Beaufort; luôn có khi có số liệu. windMaxMs tính bằng m/s. */
    public List<Finding> indices(Double uvMax, Double windMaxMs) {
        List<Finding> out = new ArrayList<>();
        if (uvMax != null) {
            long uvi = Math.round(uvMax);   // WHO: làm tròn tới số nguyên gần nhất
            Map<String, Object> fact = new LinkedHashMap<>();
            fact.put("chỉ số UV cao nhất (làm tròn)", uvi);
            fact.put("nguồn", WHO_UV);
            if (uvi < 3) {
                fact.put("nhận định của WHO", "dưới ngưỡng 3: nguy cơ tổn thương do tia UV hạn chế, trong điều kiện bình thường "
                        + "không cần biện pháp bảo vệ");
                out.add(new Finding("chat.std.uv.below", new Object[]{uvi}, fact));
            } else {
                String category = uvi >= 11 ? "Extreme" : uvi >= 8 ? "Very high" : uvi >= 6 ? "High" : "Moderate";
                fact.put("mức", category);
                fact.put("nhận định của WHO", "từ ngưỡng 3 trở lên cần có biện pháp bảo vệ" + (uvi >= 8 ? "; từ 8 trở lên cần nhấn mạnh khuyến cáo này" : ""));
                out.add(new Finding(uvi >= 8 ? "chat.std.uv.strong" : "chat.std.uv.protect", new Object[]{uvi, category}, fact));
            }
        }
        if (windMaxMs != null && windMaxMs >= 0) {
            int force = beaufort(windMaxMs);
            Map<String, Object> fact = new LinkedHashMap<>();
            fact.put("tốc độ gió mạnh nhất m/s", windMaxMs);
            fact.put("cấp Beaufort", force);
            fact.put("nguồn", BEAUFORT + "; quy đổi 1 hải lý/giờ = 1852/3600 m/s, làm tròn tới hải lý/giờ nguyên rồi tra bảng");
            out.add(new Finding("chat.std.beaufort", new Object[]{windMaxMs, force}, fact));
        }
        return out;
    }

    /** Cấp Beaufort (0-12) của tốc độ gió tính bằng m/s. */
    public int beaufort(double metersPerSecond) {
        long knots = Math.round(metersPerSecond * SECONDS_PER_HOUR / METERS_PER_NAUTICAL_MILE);
        int force = 0;
        for (int n = 0; n < BEAUFORT_LOWER_KNOTS.length; n++) {
            if (knots >= BEAUFORT_LOWER_KNOTS[n]) {
                force = n;
            }
        }
        return force;
    }

    private Map<String, Object> rainFact(String name, String criterion, double rainSum) {
        Map<String, Object> fact = fact(name, criterion, QD18 + ", Điều 5 khoản 17", "tổng lượng mưa dự báo trong ngày mm", rainSum);
        fact.put("lưu ý", "văn bản tính theo 24 giờ; số liệu là tổng lượng mưa dự báo trong ngày dương lịch");
        return fact;
    }

    private Map<String, Object> notMetFact(String name, String criterion, String source, String valueLabel, double value) {
        Map<String, Object> fact = new LinkedHashMap<>();
        fact.put("chưa đạt tiêu chí", name);
        fact.put("tiêu chí", criterion);
        fact.put(valueLabel, value);
        fact.put("nguồn", source);
        return fact;
    }

    private Map<String, Object> fact(String name, String criterion, String source, String valueLabel, double value) {
        Map<String, Object> fact = new LinkedHashMap<>();
        fact.put("đạt tiêu chí", name);
        fact.put("tiêu chí", criterion);
        fact.put(valueLabel, value);
        fact.put("nguồn", source);
        return fact;
    }
}
