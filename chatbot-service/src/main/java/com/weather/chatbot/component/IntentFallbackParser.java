package com.weather.chatbot.component;

import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.util.TextUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phân tích tất định: ý định rõ ràng theo từ khóa (khớp nguyên từ), mốc thời gian, số giờ và thông số mô phỏng.
 * Mọi con số đều lấy từ câu nói bằng code, không lấy từ LLM.
 */
@Component
public class IntentFallbackParser {

    private static final Pattern OBJECT_ID_PATTERN = Pattern.compile("\\b([a-f0-9]{24})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern HOURS_PATTERN = Pattern.compile("(\\d{1,3})\\s*(?:gio|tieng|h|hours?)\\b");
    private static final Pattern DAYS_PATTERN = Pattern.compile("(\\d{1,2})\\s*(?:ngay|days?)\\b");
    private static final Pattern CLAUSE_SPLIT = Pattern.compile(";|,(?!\\d)|\\bva\\b|\\band\\b|\\bdong thoi\\b");
    private static final Pattern VALUE_PATTERN = Pattern.compile("([+-])?\\s*(\\d+(?:[.,]\\d+)?)");
    private static final Pattern UP_PATTERN = Pattern.compile("\\b(?:tang|them|cong|len|increase[sd]?|rises?)\\b");
    // "ha" chỉ là "hạ" khi đứng ngay trước con số / "xuống" (để không bắt nhầm "Hà Nội").
    private static final Pattern DOWN_PATTERN = Pattern.compile(
            "\\b(?:giam|bot|tru|ha(?= (?:\\d|xuong))|xuong|decrease[sd]?|drops?)\\b");

    /** Ý định nhận ra chắc chắn từ từ khóa; empty nếu câu không nói rõ chủ đề. */
    public Optional<String> detectIntent(String message) {
        String n = " " + TextUtils.words(message) + " ";
        String accented = " " + TextUtils.accentedWords(message) + " ";
        boolean typedWithMarks = TextUtils.hasDiacritics(message);
        boolean aboutSimulation = containsAny(n, " mo phong ", " kich ban ", " phien ", " simulation ", " session ");

        if (aboutSimulation && containsAny(n, " giai thich ", " phan tich ", " nguyen nhan ", " tai sao ", " vi sao ",
                " ket qua ", " explain ", " analyze ")) {
            return Optional.of(IntentTypes.SIMULATION_EXPLAIN);
        }
        if (containsAny(n, " mo phong ", " gia su ", " kich ban ", " what if ", " simulate ", " simulation ")
                || !extractAdjustments(message).isEmpty()) {
            return Optional.of(IntentTypes.SIMULATION_PROPOSE);
        }
        // "dự báo", "bao nhiêu", "cảnh báo" bỏ dấu đều thành "bao": gõ có dấu thì so đúng chữ "bão".
        String stripped = n.replaceAll(" (du bao|canh bao|thong bao|bao nhieu|bao gio|bao lau|bao xa)(?= )", " ");
        if (accented.contains(" bão ") || containsAny(n, " ap thap ", " con bao ", " sieu bao ", " storm ", " typhoon ")
                || (!typedWithMarks && stripped.contains(" bao "))) {
            return Optional.of(IntentTypes.STORMS);
        }
        if (containsAny(accented, " lũ ", " lụt ", " ngập ")
                || containsAny(n, " lu lut ", " lu quet ", " muc nuoc ", " flood ", " floods ")
                || (!typedWithMarks && containsAny(n, " lu ", " ngap "))) {
            return Optional.of(IntentTypes.FLOODS);
        }
        if (containsAny(n, " canh bao ", " thien tai ", " advisory ", " warning ", " warnings ", " alert ", " alerts ")) {
            return Optional.of(IntentTypes.ADVISORIES);
        }
        if (containsAny(n.replace(" khong khi lanh ", " "), " chat luong khong khi ", " khong khi ", " aqi ", " bui min ",
                " pm2 5 ", " pm10 ", " o nhiem ", " air quality ", " pollution ")) {
            return Optional.of(IntentTypes.AIR_QUALITY);
        }
        boolean weatherWords = containsAny(n, " thoi tiet ", " du bao ", " nhiet do ", " do am ", " bao nhieu do ",
                " weather ", " forecast ", " temperature ", " rain ", " humidity ", " wind ")
                || containsAny(accented, " trời ", " mưa ", " nắng ", " nóng ", " lạnh ", " rét ", " gió ")
                || (!typedWithMarks && containsAny(n, " troi ", " mua ", " nang ", " nong ", " lanh "));
        return weatherWords ? Optional.of(IntentTypes.WEATHER_FORECAST_HOURLY) : Optional.empty();
    }

    /** Mốc thời gian được nhắc tới; empty nếu câu không nói (để kế thừa ngữ cảnh). */
    public Optional<TimeScope> detectTimeScope(String message) {
        String n = " " + TextUtils.words(message) + " ";
        String accented = " " + TextUtils.accentedWords(message) + " ";
        Matcher days = DAYS_PATTERN.matcher(n);
        if ((days.find() && Integer.parseInt(days.group(1)) > 1) || containsAny(n, " nhieu ngay ", " ngay toi ",
                " ngay tiep theo ", " ngay sau ", " tuan ", " hang ngay ", " week ", " weekend ", " daily ")) {
            return Optional.of(TimeScope.MULTI_DAY);
        }
        if (containsAny(n, " ngay kia ", " ngay mot ", " day after tomorrow ")) {
            return Optional.of(TimeScope.DAY_AFTER_TOMORROW);
        }
        if (containsAny(n, " ngay mai ", " sang mai ", " trua mai ", " chieu mai ", " toi mai ", " dem mai ", " tomorrow ")
                || accented.contains(" mai ")) {
            return Optional.of(TimeScope.TOMORROW);
        }
        if (containsAny(n, " hom nay ", " bay gio ", " hien tai ", " luc nay ", " sang nay ", " trua nay ",
                " chieu nay ", " toi nay ", " dem nay ", " today ", " tonight ", " now ")) {
            return Optional.of(TimeScope.TODAY);
        }
        return Optional.empty();
    }

    /** Thời lượng người dùng yêu cầu (giờ; "2 ngày" = 48). Không giới hạn ở đây: nơi dùng tự kiểm tra. */
    public Optional<Integer> extractHours(String message) {
        String n = TextUtils.normalize(message);
        Matcher hours = HOURS_PATTERN.matcher(n);
        if (hours.find()) {
            return Optional.of(Integer.parseInt(hours.group(1)));
        }
        Matcher days = DAYS_PATTERN.matcher(n);
        return days.find() ? Optional.of(Integer.parseInt(days.group(1)) * 24) : Optional.empty();
    }

    /**
     * Mức điều chỉnh theo khóa của GET /simulation/params (temperature, humidity, precipitation, windSpeed, pressure,
     * cloudCover). Mỗi mệnh đề cần đủ: đại lượng + chiều tăng / giảm + con số.
     */
    public Map<String, Double> extractAdjustments(String message) {
        Map<String, Double> out = new LinkedHashMap<>();
        String n = TextUtils.normalize(message);
        n = DAYS_PATTERN.matcher(HOURS_PATTERN.matcher(n).replaceAll(" ")).replaceAll(" ").replace("pm2.5", " ");
        for (String clause : CLAUSE_SPLIT.split(n)) {
            Matcher value = VALUE_PATTERN.matcher(clause);
            if (!value.find()) {
                continue;
            }
            boolean down = "-".equals(value.group(1)) || DOWN_PATTERN.matcher(clause).find();
            boolean up = "+".equals(value.group(1)) || UP_PATTERN.matcher(clause).find();
            if (!up && !down) {
                continue;
            }
            String key = parameterOf(clause, value.group(2));
            if (key != null) {
                double v = Double.parseDouble(value.group(2).replace(',', '.'));
                out.put(key, down ? -v : v);
            }
        }
        return out;
    }

    private String parameterOf(String clause, String number) {
        String words = " " + clause.replaceAll("[^a-z0-9]+", " ") + " ";
        if (containsAny(words, " do am ", " humidity ")) {
            return "humidity";
        }
        if (containsAny(words, " ap suat ", " khi ap ", " pressure ")) {
            return "pressure";
        }
        if (containsAny(words, " nhiet do ", " nhiet ", " temperature ", " temp ", " nong ", " lanh ")) {
            return "temperature";
        }
        if (containsAny(words, " luong may ", " do may ", " phu may ", " giam may ", " tang may ", " may tang ",
                " may giam ", " cloud ")) {
            return "cloudCover";
        }
        if (containsAny(words, " mua ", " rain ", " precipitation ")) {
            return "precipitation";
        }
        if (containsAny(words, " gio ", " wind ")) {
            return "windSpeed";
        }
        // "tăng 2 độ" / "+2°C" không nói đại lượng thì là nhiệt độ.
        return Pattern.compile(Pattern.quote(number) + "\\s*(?:do\\b|°)").matcher(clause).find() ? "temperature" : null;
    }

    public String extractSessionId(String raw) {
        if (raw == null) {
            return null;
        }
        Matcher m = OBJECT_ID_PATTERN.matcher(raw);
        return m.find() ? m.group(1) : null;
    }

    /**
     * Tạo đoạn giải thích chi tiết theo các mốc giờ (+1h, +6h, +12h, +24h) từ kết quả mô phỏng thật.
     */
    @SuppressWarnings("unchecked")
    public String buildSimulationExplanation(Map<String, Object> session,
                                             Map<String, Object> regionSeries,
                                             String locale) {
        boolean isEn = "en".equalsIgnoreCase(locale);
        String scenarioName = stringVal(session.get("scenarioName"), "Kịch bản mô phỏng");
        String regionName = stringVal(regionSeries.get("regionName"),
                stringVal(regionSeries.get("regionCode"), "Việt Nam"));
        List<Map<String, Object>> hours = regionSeries.get("hours") instanceof List<?> list
                ? (List<Map<String, Object>>) list
                : List.of();

        if (hours.isEmpty()) {
            return isEn
                    ? "Session " + scenarioName + " currently has no hourly comparison points for " + regionName + "."
                    : "Phiên mô phỏng \"" + scenarioName + "\" hiện chưa có chuỗi dữ liệu theo giờ cho " + regionName + ".";
        }

        List<Integer> checkpoints = selectCheckpoints(hours.size());
        StringBuilder sb = new StringBuilder();
        if (isEn) {
            sb.append("Simulation explanation for \"").append(scenarioName).append("\" in ").append(regionName).append(":\n");
        } else {
            sb.append("Giải thích kết quả mô phỏng \"").append(scenarioName).append("\" tại ").append(regionName).append(":\n");
        }

        double maxAbsTempDelta = 0;
        double maxAbsRainDelta = 0;
        for (int idx : checkpoints) {
            Map<String, Object> h = hours.get(idx);
            Map<String, Object> base = asMap(h.get("baseline"));
            Map<String, Object> pred = asMap(h.get("predicted"));

            double tempDelta = delta(pred.get("temp"), base.get("temp"));
            double humDelta = delta(pred.get("humidity"), base.get("humidity"));
            double rainDelta = delta(pred.get("precipitation"), base.get("precipitation"));
            double windDelta = delta(pred.get("windSpeed"), base.get("windSpeed"));
            maxAbsTempDelta = Math.max(maxAbsTempDelta, Math.abs(tempDelta));
            maxAbsRainDelta = Math.max(maxAbsRainDelta, Math.abs(rainDelta));

            sb.append(String.format(Locale.US,
                    "- +%dh: nhiệt độ %+.2f°C (gốc %.1f → mô phỏng %.1f°C), độ ẩm %+.1f%%, mưa %+.2f mm/h, gió %+.2f m/s%n",
                    idx + 1,
                    tempDelta,
                    num(base.get("temp")),
                    num(pred.get("temp")),
                    humDelta,
                    rainDelta,
                    windDelta));
        }

        sb.append(isEn
                ? "\nPhysical mechanism: Initial perturbations propagate spatially through atmospheric advection and gradually attenuate toward the synoptic background as energy disperses."
                : "\nCơ chế vật lý: Nhiễu điều chỉnh ban đầu lan truyền ra xung quanh theo trường gió và đối lưu khí quyển (nhiệt độ tăng thường làm độ ẩm tương đối giảm theo quan hệ Clausius-Clapeyron nếu hơi nước giữ nguyên), đồng thời suy giảm dần về trạng thái nền khi năng lượng phân tán.");

        if (maxAbsTempDelta < 0.05 && maxAbsRainDelta < 0.05) {
            sb.append(isEn
                    ? " Note: perturbations in this region are very small (<0.05)."
                    : " Lưu ý: biên độ thay đổi tại khu vực này rất nhỏ (< 0.05).");
        }
        return sb.toString();
    }

    private List<Integer> selectCheckpoints(int size) {
        List<Integer> candidates = List.of(0, 5, 11, 23, size - 1);
        List<Integer> out = new ArrayList<>();
        for (int idx : candidates) {
            if (idx >= 0 && idx < size && !out.contains(idx)) {
                out.add(idx);
            }
        }
        return out;
    }

    private double delta(Object a, Object b) {
        return num(a) - num(b);
    }

    private double num(Object v) {
        return v instanceof Number n ? n.doubleValue() : 0.0;
    }

    private String stringVal(Object v, String fallback) {
        return v instanceof String s && !s.isBlank() ? s : fallback;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object obj) {
        return obj instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private boolean containsAny(String text, String... terms) {
        for (String term : terms) {
            if (text.contains(term)) {
                return true;
            }
        }
        return false;
    }

    public enum TimeScope {
        TODAY,
        TOMORROW,
        DAY_AFTER_TOMORROW,
        MULTI_DAY
    }
}
