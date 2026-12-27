package com.weather.chatbot.component;

import com.weather.chatbot.util.TextUtils;
import com.weather.chatbot.util.ValueUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.weather.chatbot.util.ValueUtils.add;
import static com.weather.chatbot.util.ValueUtils.append;
import static com.weather.chatbot.util.ValueUtils.clock;
import static com.weather.chatbot.util.ValueUtils.condition;
import static com.weather.chatbot.util.ValueUtils.number;
import static com.weather.chatbot.util.ValueUtils.percent;
import static com.weather.chatbot.util.ValueUtils.put;
import static com.weather.chatbot.util.ValueUtils.round;
import static com.weather.chatbot.util.ValueUtils.round1;
import static com.weather.chatbot.util.ValueUtils.shortDate;
import static com.weather.chatbot.util.ValueUtils.text;

/**
 * Dựng câu trả lời và bảng số liệu thời tiết từ dự báo của service2. Chỉ nêu số liệu và các phân loại có nguồn
 * ({@link MeteoStandards}); không có lời khuyên hay nhận xét chủ quan ("nóng", "lạnh", "nên mang ô"...) vì không có tiêu chuẩn
 * cho chúng. Không có số liệu nào do LLM tạo; thiếu trường thì bỏ dòng.
 */
@Component
@RequiredArgsConstructor
public class WeatherReplyBuilder {

    private static final int MAX_WARNINGS = 3;
    private static final String[] WEEKDAYS = {"Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ nhật"};
    private static final List<String> COMPASS = List.of("n", "ne", "e", "se", "s", "sw", "w", "nw");
    private static final String DATA_NOTE = "Số liệu là dự báo của mô hình Open-Meteo, không phải bản tin chính thức của cơ quan khí tượng.";

    private final ReplyComposer composer;
    private final MeteoStandards standards;
    private final IntentFallbackParser parser;

    // ---------- câu mẫu (không dùng LLM) ----------

    /** Hôm nay: hiện tại + cả ngày. today có thể rỗng nếu không lấy được dự báo ngày. */
    public String today(String place, Map<String, Object> now, Map<String, Object> today, List<Map<String, Object>> hours,
                        List<Map<String, Object>> warnings, String locale) {
        StringBuilder sb = new StringBuilder(composer.text("chat.weather.today.header", locale, place));
        List<String> current = new ArrayList<>();
        add(current, condition(now));
        add(current, part("chat.weather.temp", locale, now.get("temperature")));
        add(current, part("chat.weather.feelsLike", locale, now.get("feelsLike")));
        add(current, part("chat.weather.humidity", locale, round(now.get("humidity"))));
        add(current, part("chat.weather.rainNow", locale, now.get("precipitationMm")));
        add(current, wind(now.get("windSpeed"), now.get("windDirection"), locale));
        append(sb, composer.text("chat.weather.now", locale, String.join(", ", current)));
        if (!today.isEmpty()) {
            append(sb, composer.text("chat.weather.wholeDay", locale, String.join(", ", daySummary(today, locale))));
            details(sb, today, hours, locale);
        }
        warnings(sb, warnings, locale);
        return sb.toString();
    }

    /** Một ngày tới (ngày mai / ngày kia). */
    public String day(String place, String dayLabelKey, Map<String, Object> day, List<Map<String, Object>> hours,
                      List<Map<String, Object>> warnings, String locale) {
        StringBuilder sb = new StringBuilder(composer.text("chat.weather.day.header", locale,
                composer.text(dayLabelKey, locale), shortDate(day.get("date")), place));
        append(sb, "• " + String.join(", ", daySummary(day, locale)));
        List<String> air = new ArrayList<>();
        add(air, part("chat.weather.humidity", locale, round(day.get("humidityAvg"))));
        add(air, wind(day.get("windSpeedAvg"), day.get("windDirectionDominant"), locale));
        if (!air.isEmpty()) {
            String line = String.join(", ", air);
            append(sb, "• " + Character.toUpperCase(line.charAt(0)) + line.substring(1));
        }
        details(sb, day, hours, locale);
        warnings(sb, warnings, locale);
        return sb.toString();
    }

    public String week(String place, List<Map<String, Object>> days, List<Map<String, Object>> warnings, String locale) {
        StringBuilder sb = new StringBuilder(composer.text("chat.weather.week.header", locale, place));
        for (Map<String, Object> d : days) {
            List<String> parts = new ArrayList<>();
            add(parts, condition(d));
            parts.add(text(d, "tempMin") + "–" + text(d, "tempMax") + "°C");
            add(parts, part("chat.weather.rainChance", locale, percent(d)));
            Double rain = number(d, "precipitationSum");
            if (rain != null) {
                parts.add(composer.text("chat.weather.rainSum", locale, round1(rain)));
            }
            append(sb, "- " + shortDate(d.get("date")) + ": " + String.join(", ", parts));
            for (MeteoStandards.Finding f : standards.thresholds(number(d, "tempMax"), number(d, "tempMean"), rain)) {
                append(sb, "  " + composer.text(f.key(), locale, f.args()));
            }
        }
        warnings(sb, warnings, locale);
        return sb.toString();
    }

    // ---------- so sánh giữa các ngày (chỉ nêu chênh lệch số, không kết luận "lạnh / nóng") ----------

    /** Đại lượng của từng loại so sánh: khóa trong dự báo ngày, khóa tên i18n, đơn vị. */
    private static final Map<IntentFallbackParser.CompareMetric, List<String[]>> COMPARE_ROWS = Map.of(
            IntentFallbackParser.CompareMetric.TEMPERATURE, List.of(
                    new String[]{"tempMean", "chat.cmp.temp.mean", "°C"},
                    new String[]{"tempMin", "chat.cmp.temp.min", "°C"},
                    new String[]{"tempMax", "chat.cmp.temp.max", "°C"}),
            IntentFallbackParser.CompareMetric.RAIN, List.of(
                    new String[]{"precipitationSum", "chat.cmp.rain.sum", " mm"},
                    new String[]{"precipitationProbability", "chat.cmp.rain.chance", "%"}),
            IntentFallbackParser.CompareMetric.WIND, List.of(
                    new String[]{"windSpeedMax", "chat.cmp.wind.max", " m/s"},
                    new String[]{"windSpeedAvg", "chat.cmp.wind.avg", " m/s"}));

    /** "Mai có lạnh hơn nay không": số liệu hai ngày, chênh lệch và một câu so sánh theo đại lượng đầu tiên. */
    public String compareDays(String place, IntentFallbackParser.CompareMetric metric, String labelA, Map<String, Object> a,
                              String labelB, Map<String, Object> b, String locale) {
        StringBuilder sb = new StringBuilder(composer.text("chat.cmp.header", locale, place, labelA, shortDate(a.get("date")),
                labelB, shortDate(b.get("date"))));
        for (String[] row : COMPARE_ROWS.get(metric)) {
            Double va = compareValue(a, row[0]);
            Double vb = compareValue(b, row[0]);
            if (va != null && vb != null) {
                append(sb, composer.text("chat.cmp.row", locale, composer.text(row[1], locale), fmt(va) + row[2],
                        fmt(vb) + row[2], signedFmt(va - vb) + row[2]));
            }
        }
        String[] main = COMPARE_ROWS.get(metric).get(0);
        Double va = compareValue(a, main[0]);
        Double vb = compareValue(b, main[0]);
        if (va != null && vb != null) {
            double diff = Math.round((va - vb) * 10) / 10.0;
            String name = lowerFirst(composer.text(main[1], locale));
            String first = Character.toUpperCase(labelA.charAt(0)) + labelA.substring(1);
            append(sb, diff == 0
                    ? composer.text("chat.cmp.same", locale, name, first, labelB)
                    : composer.text("chat.cmp." + (diff > 0 ? "more" : "less"), locale, name, first, labelB,
                            fmt(Math.abs(diff)) + main[2]));
        }
        return sb.toString();
    }

    /** "Tuần này ngày nào lạnh nhất": ngày có giá trị thấp nhất / cao nhất của từng đại lượng trong các ngày dự báo. */
    public String extremeDays(String place, IntentFallbackParser.CompareMetric metric, List<Map<String, Object>> days,
                              String locale) {
        StringBuilder sb = new StringBuilder(composer.text("chat.cmp.extreme.header", locale, place, days.size()));
        for (String[] row : COMPARE_ROWS.get(metric)) {
            Map<String, Object> low = null;
            Map<String, Object> high = null;
            for (Map<String, Object> d : days) {
                Double v = compareValue(d, row[0]);
                if (v == null) {
                    continue;
                }
                if (low == null || v < compareValue(low, row[0])) {
                    low = d;
                }
                if (high == null || v > compareValue(high, row[0])) {
                    high = d;
                }
            }
            if (low != null) {
                append(sb, composer.text("chat.cmp.extreme.row", locale, composer.text(row[1], locale),
                        shortDate(low.get("date")), fmt(compareValue(low, row[0])) + row[2],
                        shortDate(high.get("date")), fmt(compareValue(high, row[0])) + row[2]));
            }
        }
        return sb.toString();
    }

    /**
     * "Hà Nội có lạnh hơn Đà Nẵng không": số liệu một ngày của hai nơi, chênh lệch và một câu so sánh theo đại lượng đầu tiên
     * của từng loại. dayLabel: "hôm nay" / "ngày mai" / "ngày kia".
     */
    public String comparePlaces(String placeA, Map<String, Object> a, String placeB, Map<String, Object> b, String dayLabel,
                                List<IntentFallbackParser.CompareMetric> metrics, String locale) {
        StringBuilder sb = new StringBuilder(composer.text("chat.cmp.places.header", locale, dayLabel,
                shortDate(a.get("date")), placeA, placeB));
        for (IntentFallbackParser.CompareMetric metric : metrics) {
            for (String[] row : COMPARE_ROWS.get(metric)) {
                Double va = compareValue(a, row[0]);
                Double vb = compareValue(b, row[0]);
                if (va != null && vb != null) {
                    append(sb, composer.text("chat.cmp.row", locale, composer.text(row[1], locale), fmt(va) + row[2],
                            fmt(vb) + row[2], signedFmt(va - vb) + row[2]));
                }
            }
        }
        for (IntentFallbackParser.CompareMetric metric : metrics) {
            String[] main = COMPARE_ROWS.get(metric).get(0);
            Double va = compareValue(a, main[0]);
            Double vb = compareValue(b, main[0]);
            if (va != null && vb != null) {
                double diff = Math.round((va - vb) * 10) / 10.0;
                String name = lowerFirst(composer.text(main[1], locale));
                append(sb, diff == 0
                        ? composer.text("chat.cmp.same", locale, name, placeA, placeB)
                        : composer.text("chat.cmp." + (diff > 0 ? "more" : "less"), locale, name, placeA, placeB,
                                fmt(Math.abs(diff)) + main[2]));
            }
        }
        return sb.toString();
    }

    /** "Tuần này Hà Nội có lạnh hơn Đà Nẵng không": từng ngày, đại lượng đầu tiên của từng loại ở hai nơi và chênh lệch. */
    public String comparePlacesDays(String placeA, List<Map<String, Object>> a, String placeB, List<Map<String, Object>> b,
                                    List<IntentFallbackParser.CompareMetric> metrics, String locale) {
        StringBuilder sb = new StringBuilder(composer.text("chat.cmp.places.days.header", locale, placeA, placeB));
        for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
            List<String> parts = new ArrayList<>();
            for (IntentFallbackParser.CompareMetric metric : metrics) {
                String[] main = COMPARE_ROWS.get(metric).get(0);
                Double va = compareValue(a.get(i), main[0]);
                Double vb = compareValue(b.get(i), main[0]);
                if (va != null && vb != null) {
                    parts.add(composer.text("chat.cmp.places.days.part", locale, lowerFirst(composer.text(main[1], locale)),
                            fmt(va) + main[2], fmt(vb) + main[2], signedFmt(va - vb) + main[2]));
                }
            }
            if (!parts.isEmpty()) {
                append(sb, "• " + shortDate(a.get(i).get("date")) + ": " + String.join("; ", parts));
            }
        }
        return sb.toString();
    }

    /** Bảng số liệu của phần so sánh hai nơi (cho LLM viết lại câu trả lời): từng ngày, giá trị ở từng nơi. */
    public Map<String, Object> comparePlacesFacts(String placeA, List<Map<String, Object>> a, String placeB,
                                                  List<Map<String, Object>> b, List<IntentFallbackParser.CompareMetric> metrics) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("so sánh", placeA + " với " + placeB);
        facts.put("lưu ý dữ liệu", DATA_NOTE);
        facts.put("lưu ý", "chỉ so sánh số liệu; không có tiêu chuẩn chính thức để kết luận lạnh / nóng");
        for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
            Map<String, Object> values = new LinkedHashMap<>();
            for (IntentFallbackParser.CompareMetric metric : metrics) {
                for (String[] row : COMPARE_ROWS.get(metric)) {
                    String name = composer.text(row[1], "vi") + " (" + row[2].trim() + ")";
                    put(values, name + " tại " + placeA, compareValue(a.get(i), row[0]));
                    put(values, name + " tại " + placeB, compareValue(b.get(i), row[0]));
                }
            }
            facts.put("ngày " + shortDate(a.get(i).get("date")), values);
        }
        return facts;
    }

    /** Bảng số liệu của phần so sánh (cho LLM viết lại câu trả lời). */
    public Map<String, Object> compareFacts(String place, IntentFallbackParser.CompareMetric metric,
                                            List<String> labels, List<Map<String, Object>> days) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("nơi", place);
        facts.put("lưu ý dữ liệu", DATA_NOTE);
        facts.put("lưu ý", "chỉ so sánh số liệu; không có tiêu chuẩn chính thức để kết luận lạnh / nóng");
        for (int i = 0; i < days.size(); i++) {
            Map<String, Object> d = days.get(i);
            Map<String, Object> values = new LinkedHashMap<>();
            for (String[] row : COMPARE_ROWS.get(metric)) {
                put(values, composer.text(row[1], "vi") + " (" + row[2].trim() + ")", compareValue(d, row[0]));
            }
            facts.put((labels.isEmpty() ? "ngày" : labels.get(i)) + " " + shortDate(d.get("date")), values);
        }
        return facts;
    }

    /** Giá trị để so; xác suất mưa đổi về % (API có thể trả 0..1). */
    private static Double compareValue(Map<String, Object> day, String key) {
        if ("precipitationProbability".equals(key)) {
            Long p = percent(day);
            return p == null ? null : p.doubleValue();
        }
        return number(day, key);
    }

    private static String lowerFirst(String s) {
        return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    private static String fmt(double v) {
        return BigDecimal.valueOf(Math.round(v * 100) / 100.0).stripTrailingZeros().toPlainString();
    }

    private static String signedFmt(double v) {
        double r = Math.round(v * 100) / 100.0;
        return (r > 0 ? "+" : "") + fmt(r);
    }

    /** "Cuối tuần" thì chỉ giữ thứ Bảy / Chủ nhật gần nhất; câu khác giữ nguyên. */
    public List<Map<String, Object>> daysAsked(String message, List<Map<String, Object>> days) {
        String n = " " + TextUtils.words(message) + " ";
        if (!n.contains(" cuoi tuan ") && !n.contains(" weekend ")) {
            // "3 ngày tới": chỉ giữ 3 ngày đầu.
            Optional<Integer> wanted = parser.extractDays(message);
            return wanted.isPresent() && wanted.get() >= 2 && wanted.get() < days.size()
                    ? days.subList(0, wanted.get()) : days;
        }
        List<Map<String, Object>> weekend = days.stream()
                .filter(d -> {
                    String date = Objects.toString(d.get("date"), "");
                    if (date.length() != 10) {
                        return false;
                    }
                    DayOfWeek day = LocalDate.parse(date).getDayOfWeek();
                    return day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY;
                })
                .limit(2)
                .toList();
        return weekend.isEmpty() ? days : weekend;
    }

    private List<String> daySummary(Map<String, Object> day, String locale) {
        List<String> parts = new ArrayList<>();
        add(parts, condition(day));
        if (day.get("tempMin") != null || day.get("tempMax") != null) {
            parts.add(text(day, "tempMin") + "°C – " + text(day, "tempMax") + "°C");
        }
        if (day.get("feelsLikeMax") != null) {
            parts.add(composer.text("chat.weather.feelsLikeRange", locale, text(day, "feelsLikeMin"), day.get("feelsLikeMax")));
        }
        add(parts, part("chat.weather.rainChance", locale, percent(day)));
        Double sum = number(day, "precipitationSum");
        if (sum != null && sum > 0) {
            parts.add(composer.text("chat.weather.rainSum", locale, round1(sum)));
        }
        return parts;
    }

    private void details(StringBuilder sb, Map<String, Object> day, List<Map<String, Object>> hours, String locale) {
        String rainHours = rainHours(hours, day.get("date"));
        if (!rainHours.isEmpty()) {
            append(sb, composer.text("chat.weather.rainHours", locale, rainHours));
        }
        String sunrise = clock(day.get("sunrise"));
        String sunset = clock(day.get("sunset"));
        if (!sunrise.isEmpty() && !sunset.isEmpty()) {
            append(sb, composer.text("chat.weather.sun", locale, sunrise, sunset));
        }
        for (MeteoStandards.Finding f : findings(day)) {
            append(sb, composer.text(f.key(), locale, f.args()));
        }
    }

    private List<MeteoStandards.Finding> findings(Map<String, Object> day) {
        List<MeteoStandards.Finding> all = new ArrayList<>(
                standards.thresholds(number(day, "tempMax"), number(day, "tempMean"), number(day, "precipitationSum")));
        all.addAll(standards.indices(number(day, "uvIndexMax"), number(day, "windSpeedMax")));
        return all;
    }

    private void warnings(StringBuilder sb, List<Map<String, Object>> warnings, String locale) {
        warnings.stream()
                .filter(w -> !Objects.toString(w.get("title"), "").isBlank())
                .map(w -> {
                    String from = Objects.toString(w.get("from"), "");
                    return w.get("title") + (from.length() >= 10 ? " (" + shortDate(from) + ")" : "");
                })
                .distinct()
                .limit(MAX_WARNINGS)
                .forEach(t -> append(sb, composer.text("chat.weather.warning", locale, t)));
    }

    /** Các khoảng giờ có lượng mưa dự báo lớn hơn 0 mm trong ngày (một sự thật của số liệu, không phải ngưỡng tự đặt). */
    private String rainHours(List<Map<String, Object>> hours, Object date) {
        List<Integer> wet = hours.stream()
                .filter(h -> String.valueOf(h.get("time")).startsWith(date + "T"))
                .filter(h -> {
                    Double mm = number(h, "precipitationMm");
                    return mm != null && mm > 0;
                })
                .map(h -> Integer.parseInt(String.valueOf(h.get("time")).substring(11, 13)))
                .toList();
        List<String> ranges = new ArrayList<>();
        for (int i = 0; i < wet.size(); i++) {
            int from = wet.get(i);
            while (i + 1 < wet.size() && wet.get(i + 1) == wet.get(i) + 1) {
                i++;
            }
            ranges.add(from == wet.get(i) ? from + "h" : from + "–" + wet.get(i) + "h");
        }
        return String.join(", ", ranges);
    }

    // ---------- bảng số liệu cho LLM (khóa tiếng Việt, đã chuẩn hóa đơn vị) ----------

    public Map<String, Object> todayFacts(String place, Map<String, Object> now, Map<String, Object> today,
                                          List<Map<String, Object>> hours, List<Map<String, Object>> warnings) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("nơi", place);
        facts.put("lưu ý dữ liệu", DATA_NOTE);
        Map<String, Object> current = new LinkedHashMap<>();
        put(current, "trạng thái", condition(now));
        put(current, "nhiệt độ °C", round1(now.get("temperature")));
        put(current, "cảm giác như °C", round1(now.get("feelsLike")));
        put(current, "độ ẩm %", round(now.get("humidity")));
        put(current, "lượng mưa mm", round1(now.get("precipitationMm")));
        put(current, "gió", windFacts(now.get("windSpeed"), now.get("windDirection")));
        put(current, "UV", round1(now.get("uvIndex")));
        facts.put("hiện tại", current);
        if (!today.isEmpty()) {
            facts.put("cả ngày hôm nay", dayDetails(today, hours));
            Map<String, Object> rest = restOfDay(today, now, hours);
            Map<String, Object> ahead = new LinkedHashMap<>();
            put(ahead, "nhiệt độ thấp nhất °C", round1(rest.get("tempMin")));
            put(ahead, "nhiệt độ cao nhất °C", round1(rest.get("tempMax")));
            put(ahead, "khả năng mưa cao nhất %", percent(rest));
            facts.put("từ bây giờ đến hết ngày", ahead);
        }
        putWarnings(facts, warnings);
        return facts;
    }

    /** dayLabel: "ngày mai" / "ngày kia". */
    public Map<String, Object> dayFacts(String place, String dayLabel, Map<String, Object> day,
                                        List<Map<String, Object>> hours, List<Map<String, Object>> warnings) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("nơi", place);
        facts.put("lưu ý dữ liệu", DATA_NOTE);
        facts.put("ngày được hỏi", dayLabel + " (" + shortDate(day.get("date")) + ")");
        facts.put("dự báo", dayDetails(day, hours));
        putWarnings(facts, warnings);
        return facts;
    }

    public Map<String, Object> weekFacts(String place, List<Map<String, Object>> days, List<Map<String, Object>> warnings) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("nơi", place);
        facts.put("lưu ý dữ liệu", DATA_NOTE);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> d : days) {
            Map<String, Object> item = new LinkedHashMap<>();
            put(item, "ngày", shortDate(d.get("date")));
            put(item, "thứ", weekday(d.get("date")));
            put(item, "trạng thái", condition(d));
            put(item, "nhiệt độ thấp nhất °C", round1(d.get("tempMin")));
            put(item, "nhiệt độ cao nhất °C", round1(d.get("tempMax")));
            put(item, "khả năng mưa %", percent(d));
            put(item, "tổng lượng mưa mm", round1(d.get("precipitationSum")));
            List<Map<String, Object>> std = standards.thresholds(number(d, "tempMax"), number(d, "tempMean"),
                    number(d, "precipitationSum")).stream().map(MeteoStandards.Finding::fact).toList();
            if (!std.isEmpty()) {
                item.put("đạt tiêu chí theo văn bản", std);
            }
            list.add(item);
        }
        facts.put("các ngày", list);
        putWarnings(facts, warnings);
        return facts;
    }

    private Map<String, Object> dayDetails(Map<String, Object> day, List<Map<String, Object>> hours) {
        Map<String, Object> out = new LinkedHashMap<>();
        put(out, "ngày", shortDate(day.get("date")));
        put(out, "thứ", weekday(day.get("date")));
        put(out, "trạng thái", condition(day));
        put(out, "nhiệt độ thấp nhất °C", round1(day.get("tempMin")));
        put(out, "nhiệt độ cao nhất °C", round1(day.get("tempMax")));
        put(out, "nhiệt độ trung bình °C", round1(day.get("tempMean")));
        put(out, "cảm giác như thấp nhất °C", round1(day.get("feelsLikeMin")));
        put(out, "cảm giác như cao nhất °C", round1(day.get("feelsLikeMax")));
        put(out, "khả năng mưa %", percent(day));
        put(out, "tổng lượng mưa mm", round1(day.get("precipitationSum")));
        put(out, "giờ có lượng mưa dự báo trên 0 mm", rainHours(hours, day.get("date")));
        put(out, "độ ẩm trung bình %", round(day.get("humidityAvg")));
        put(out, "gió", windFacts(day.get("windSpeedAvg"), day.get("windDirectionDominant")));
        put(out, "gió mạnh nhất m/s", round1(day.get("windSpeedMax")));
        put(out, "UV cao nhất", round1(day.get("uvIndexMax")));
        put(out, "mặt trời mọc", clock(day.get("sunrise")));
        put(out, "mặt trời lặn", clock(day.get("sunset")));
        List<Map<String, Object>> std = findings(day).stream().map(MeteoStandards.Finding::fact).toList();
        if (!std.isEmpty()) {
            out.put("đối chiếu tiêu chuẩn (có nguồn)", std);
        }
        return out;
    }

    /** Số liệu từ giờ hiện tại đến hết ngày. */
    private Map<String, Object> restOfDay(Map<String, Object> today, Map<String, Object> now,
                                          List<Map<String, Object>> hours) {
        String date = Objects.toString(today.get("date"), "");
        String from = Objects.toString(now.get("time"), "");
        List<Map<String, Object>> rest = hours.stream()
                .filter(h -> String.valueOf(h.get("time")).startsWith(date + "T"))
                .filter(h -> String.valueOf(h.get("time")).compareTo(from) >= 0)
                .toList();
        Map<String, Object> out = new HashMap<>(today);
        rest.stream().map(h -> number(h, "temperature")).filter(Objects::nonNull).mapToDouble(Double::doubleValue)
                .min().ifPresent(v -> out.put("tempMin", v));
        rest.stream().map(h -> number(h, "temperature")).filter(Objects::nonNull).mapToDouble(Double::doubleValue)
                .max().ifPresent(v -> out.put("tempMax", v));
        rest.stream().map(ValueUtils::percent).filter(Objects::nonNull).mapToLong(Long::longValue)
                .max().ifPresent(v -> {
                    out.put("precipitationProbability", v / 100.0);
                    out.remove("precipitationSum");
                });
        return out;
    }

    private Map<String, Object> windFacts(Object speed, Object direction) {
        if (speed == null) {
            return null;
        }
        Map<String, Object> wind = new LinkedHashMap<>();
        if (direction instanceof Number degrees) {
            String point = COMPASS.get((int) Math.floorMod(Math.round(degrees.doubleValue() / 45), 8L));
            wind.put("hướng", composer.text("chat.weather.compass." + point, "vi"));
        }
        wind.put("tốc độ m/s", round1(speed));
        return wind;
    }

    private void putWarnings(Map<String, Object> facts, List<Map<String, Object>> warnings) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> w : warnings) {
            Map<String, Object> item = new LinkedHashMap<>();
            put(item, "cảnh báo", w.get("title"));
            put(item, "từ", shortDate(w.get("from")));
            put(item, "đến", shortDate(w.get("to")));
            if (!item.isEmpty()) {
                list.add(item);
            }
        }
        if (!list.isEmpty()) {
            facts.put("cảnh báo đang hiệu lực (do hệ thống cảnh báo của service1 tạo)", list.stream().limit(MAX_WARNINGS).toList());
        }
    }

    // ---------- đọc số liệu ----------

    private String weekday(Object date) {
        String d = Objects.toString(date, "");
        return d.length() == 10 ? WEEKDAYS[LocalDate.parse(d).getDayOfWeek().getValue() - 1] : null;
    }

    private String wind(Object speed, Object direction, String locale) {
        if (speed == null) {
            return "";
        }
        if (!(direction instanceof Number degrees)) {
            return composer.text("chat.weather.wind", locale, speed);
        }
        String point = COMPASS.get((int) Math.floorMod(Math.round(degrees.doubleValue() / 45), 8L));
        return composer.text("chat.weather.windFrom", locale, speed, composer.text("chat.weather.compass." + point, locale));
    }

    private String part(String key, String locale, Object value) {
        return value == null ? "" : composer.text(key, locale, value);
    }

}
