package com.weather.chatbot.component;

import com.weather.chatbot.config.AppProperties;
import com.weather.chatbot.util.TextUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Dựng câu trả lời thời tiết từ dữ liệu dự báo của service2: trả lời thẳng điều được hỏi, rồi chi tiết, lời khuyên theo
 * ngưỡng (app.chat.advice) và cảnh báo đang hiệu lực. Không có số liệu nào do LLM tạo; thiếu trường thì bỏ dòng.
 */
@Component
@RequiredArgsConstructor
public class WeatherReplyBuilder {

    private static final int MAX_WARNINGS = 3;
    private static final List<String> COMPASS = List.of("n", "ne", "e", "se", "s", "sw", "w", "nw");

    private final ReplyComposer composer;
    private final AppProperties props;

    /** Điều người dùng muốn biết. */
    public enum Topic {
        GENERAL,
        CLOTHES,
        RAIN,
        HEAT,
        WIND,
        OUTDOOR
    }

    public Topic topicOf(String message) {
        String n = " " + TextUtils.words(message) + " ";
        String accented = " " + TextUtils.accentedWords(message) + " ";
        boolean marks = TextUtils.hasDiacritics(message);
        if (has(accented, " áo mưa ", " mang ô ", " che ô ", " mang dù ") || has(n, " ao mua ", " umbrella ", " raincoat ")) {
            return Topic.RAIN;
        }
        if (has(accented, " mặc ", " áo ấm ", " áo khoác ", " lạnh ", " rét ") || has(n, " ao am ", " ao khoac ", " wear ")
                || (!marks && has(n, " mac ", " lanh "))) {
            return Topic.CLOTHES;
        }
        if (has(n, " di choi ", " chay bo ", " da bong ", " da banh ", " picnic ", " da ngoai ", " tam bien ", " phoi ",
                " du lich ", " dap xe ", " outdoor ")) {
            return Topic.OUTDOOR;
        }
        if (accented.contains(" mưa ") || n.contains(" rain ") || (!marks && n.contains(" mua "))) {
            return Topic.RAIN;
        }
        if (has(accented, " nóng ", " nắng ") || has(n, " uv ", " hot ") || (!marks && has(n, " nong ", " nang "))) {
            return Topic.HEAT;
        }
        return accented.contains(" gió ") || has(n, " wind ", " gio manh ") ? Topic.WIND : Topic.GENERAL;
    }

    /** Hôm nay: hiện tại + cả ngày. today có thể rỗng nếu không lấy được dự báo ngày. */
    public String today(String place, Topic topic, Map<String, Object> now, Map<String, Object> today,
                        List<Map<String, Object>> hours, List<Map<String, Object>> warnings, String locale) {
        StringBuilder sb = new StringBuilder();
        Map<String, Object> ahead = restOfDay(today, now, hours);
        append(sb, verdict(topic, ahead, locale));
        append(sb, composer.text("chat.weather.today.header", locale, place));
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
        advice(sb, topic, ahead, locale);
        warnings(sb, warnings, locale);
        return sb.toString();
    }

    /** Số liệu từ giờ hiện tại đến hết ngày (nhiệt độ sáng sớm đã qua không còn là lý do khuyên mặc ấm). */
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
        rest.stream().map(this::percent).filter(Objects::nonNull).mapToLong(Long::longValue)
                .max().ifPresent(v -> {
                    out.put("precipitationProbability", v / 100.0);
                    out.remove("precipitationSum");
                });
        return out;
    }

    /** Một ngày tới (ngày mai / ngày kia). */
    public String day(String place, String dayLabelKey, Topic topic, Map<String, Object> day,
                      List<Map<String, Object>> hours, List<Map<String, Object>> warnings, String locale) {
        StringBuilder sb = new StringBuilder();
        append(sb, verdict(topic, day, locale));
        append(sb, composer.text("chat.weather.day.header", locale, composer.text(dayLabelKey, locale),
                shortDate(day.get("date")), place));
        append(sb, "• " + String.join(", ", daySummary(day, locale)));
        List<String> air = new ArrayList<>();
        add(air, part("chat.weather.humidity", locale, round(day.get("humidityAvg"))));
        add(air, wind(day.get("windSpeedAvg"), day.get("windDirectionDominant"), locale));
        if (!air.isEmpty()) {
            String line = String.join(", ", air);
            append(sb, "• " + Character.toUpperCase(line.charAt(0)) + line.substring(1));
        }
        details(sb, day, hours, locale);
        advice(sb, topic, day, locale);
        warnings(sb, warnings, locale);
        return sb.toString();
    }

    public String week(String place, Topic topic, List<Map<String, Object>> days, List<Map<String, Object>> warnings,
                       String locale) {
        List<String> rainy = days.stream().filter(this::rainLikely).map(d -> shortDate(d.get("date"))).toList();
        String rainLine = rainy.isEmpty() ? composer.text("chat.weather.week.dry", locale)
                : composer.text("chat.weather.week.rainy", locale, String.join(", ", rainy));
        StringBuilder sb = new StringBuilder();
        if (topic == Topic.RAIN) {
            append(sb, rainLine);
        }
        append(sb, composer.text("chat.weather.week.header", locale, place));
        for (Map<String, Object> d : days) {
            List<String> parts = new ArrayList<>();
            add(parts, condition(d));
            parts.add(text(d, "tempMin") + "–" + text(d, "tempMax") + "°C");
            add(parts, part("chat.weather.rainChance", locale, percent(d)));
            append(sb, "- " + shortDate(d.get("date")) + ": " + String.join(", ", parts));
        }
        days.stream().filter(d -> number(d, "tempMax") != null)
                .max(Comparator.comparingDouble(d -> number(d, "tempMax")))
                .ifPresent(d -> append(sb, composer.text("chat.weather.week.hottest", locale, shortDate(d.get("date")),
                        d.get("tempMax"))));
        days.stream().filter(d -> number(d, "tempMin") != null)
                .min(Comparator.comparingDouble(d -> number(d, "tempMin")))
                .ifPresent(d -> append(sb, composer.text("chat.weather.week.coldest", locale, shortDate(d.get("date")),
                        d.get("tempMin"))));
        if (topic != Topic.RAIN) {
            append(sb, rainLine);
        }
        warnings(sb, warnings, locale);
        return sb.toString();
    }

    /** "Cuối tuần" thì chỉ giữ thứ Bảy / Chủ nhật gần nhất; câu khác giữ nguyên. */
    public List<Map<String, Object>> daysAsked(String message, List<Map<String, Object>> days) {
        String n = " " + TextUtils.words(message) + " ";
        if (!has(n, " cuoi tuan ", " weekend ")) {
            return days;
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

    // ---------- các phần của câu trả lời ----------

    /** Câu trả lời thẳng cho điều được hỏi; rỗng nếu hỏi chung hoặc thiếu số liệu. */
    private String verdict(Topic topic, Map<String, Object> day, String locale) {
        AppProperties.Advice limits = props.getChat().getAdvice();
        Double min = number(day, "tempMin");
        Double max = number(day, "tempMax");
        Long chance = percent(day);
        Double wind = number(day, "windSpeedMax");
        return switch (topic) {
            case CLOTHES -> min == null ? "" : composer.text(min <= limits.getColdTemp() ? "chat.weather.clothes.warm"
                    : min <= limits.getCoolTemp() ? "chat.weather.clothes.light" : "chat.weather.clothes.none",
                    locale, day.get("tempMin"), text(day, "tempMax"));
            case RAIN -> chance == null ? "" : composer.text(rainLikely(day) ? "chat.weather.rain.likely"
                    : rainPossible(day) ? "chat.weather.rain.possible" : "chat.weather.rain.unlikely", locale, chance);
            case HEAT -> max == null ? "" : composer.text(max >= limits.getHotTemp() ? "chat.weather.heat.hot"
                    : max >= limits.getWarmTemp() ? "chat.weather.heat.warm" : "chat.weather.heat.mild",
                    locale, day.get("tempMax"));
            case WIND -> wind == null ? "" : composer.text(wind >= limits.getStrongWind() ? "chat.weather.wind.strong"
                    : "chat.weather.wind.light", locale, day.get("windSpeedMax"));
            case OUTDOOR -> max == null && chance == null ? "" : composer.text(rainLikely(day) || thundery(day)
                    ? "chat.weather.outdoor.bad"
                    : (max != null && max >= limits.getHotTemp()) || rainPossible(day) ? "chat.weather.outdoor.careful"
                    : "chat.weather.outdoor.good", locale);
            case GENERAL -> "";
        };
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
            parts.add(composer.text("chat.weather.rainSum", locale, day.get("precipitationSum")));
        }
        return parts;
    }

    private void details(StringBuilder sb, Map<String, Object> day, List<Map<String, Object>> hours, String locale) {
        String rainHours = rainHours(hours, day.get("date"));
        if (!rainHours.isEmpty()) {
            append(sb, composer.text("chat.weather.rainHours", locale, rainHours));
        }
        Long uv = round(day.get("uvIndexMax"));
        if (uv != null) {
            String level = uv >= 8 ? "veryHigh" : uv >= 6 ? "high" : uv >= 3 ? "moderate" : "low";
            append(sb, composer.text("chat.weather.uv", locale, uv, composer.text("chat.weather.uv." + level, locale)));
        }
        String sunrise = clock(day.get("sunrise"));
        String sunset = clock(day.get("sunset"));
        if (!sunrise.isEmpty() && !sunset.isEmpty()) {
            append(sb, composer.text("chat.weather.sun", locale, sunrise, sunset));
        }
    }

    private void advice(StringBuilder sb, Topic topic, Map<String, Object> day, String locale) {
        AppProperties.Advice limits = props.getChat().getAdvice();
        List<String> tips = new ArrayList<>();
        if (topic != Topic.RAIN && rainPossible(day)) {
            tips.add(composer.text("chat.weather.tip.umbrella", locale));
        }
        Double min = number(day, "tempMin");
        if (topic != Topic.CLOTHES && min != null && min <= limits.getCoolTemp()) {
            tips.add(composer.text(min <= limits.getColdTemp() ? "chat.weather.tip.cold" : "chat.weather.tip.cool", locale));
        }
        Double max = number(day, "tempMax");
        if (max != null && max >= limits.getHotTemp()) {
            tips.add(composer.text("chat.weather.tip.hot", locale));
        }
        Double uv = number(day, "uvIndexMax");
        if (uv != null && uv >= limits.getHighUv()) {
            tips.add(composer.text("chat.weather.tip.uv", locale));
        }
        Double wind = number(day, "windSpeedMax");
        if (wind != null && wind >= limits.getStrongWind()) {
            tips.add(composer.text("chat.weather.tip.wind", locale));
        }
        if (thundery(day)) {
            tips.add(composer.text("chat.weather.tip.thunder", locale));
        }
        if (!tips.isEmpty()) {
            append(sb, composer.text("chat.weather.tips", locale, String.join(" ", tips)));
        }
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

    /** Các khoảng giờ dễ mưa trong ngày, vd. "14–17h, 21h". */
    private String rainHours(List<Map<String, Object>> hours, Object date) {
        List<Integer> wet = hours.stream()
                .filter(h -> String.valueOf(h.get("time")).startsWith(date + "T"))
                .filter(h -> {
                    Double mm = number(h, "precipitationMm");
                    Long chance = percent(h);
                    return (mm != null && mm >= 0.5)
                            || (chance != null && chance >= props.getChat().getAdvice().getRainLikelyPercent());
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

    // ---------- đọc số liệu ----------

    private boolean rainLikely(Map<String, Object> day) {
        Long chance = percent(day);
        Double sum = number(day, "precipitationSum");
        return (chance != null && chance >= props.getChat().getAdvice().getRainLikelyPercent()) || (sum != null && sum >= 5);
    }

    private boolean rainPossible(Map<String, Object> day) {
        Long chance = percent(day);
        Double sum = number(day, "precipitationSum");
        return rainLikely(day) || (chance != null && chance >= props.getChat().getAdvice().getRainPossiblePercent())
                || (sum != null && sum >= 0.5);
    }

    private boolean thundery(Map<String, Object> day) {
        Object risk = day.get("thunderRisk");
        return "HIGH".equals(risk) || "VERY_HIGH".equals(risk);
    }

    /** Xác suất mưa theo %, API có thể trả 0..1. */
    private Long percent(Map<String, Object> map) {
        Double p = number(map, "precipitationProbability");
        return p == null ? null : Math.round(p <= 1.0 ? p * 100 : p);
    }

    private Double number(Map<String, Object> map, String key) {
        return map.get(key) instanceof Number n ? n.doubleValue() : null;
    }

    private Long round(Object value) {
        return value instanceof Number n ? Math.round(n.doubleValue()) : null;
    }

    private String text(Map<String, Object> map, String key) {
        return Objects.toString(map.get(key), "--");
    }

    private String condition(Map<String, Object> map) {
        return map.get("condition") instanceof Map<?, ?> c && c.get("description") != null
                ? String.valueOf(c.get("description")) : "";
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

    private String shortDate(Object date) {
        String d = Objects.toString(date, "");
        return d.length() >= 10 ? d.substring(8, 10) + "/" + d.substring(5, 7) : d;
    }

    private String clock(Object isoTime) {
        String t = Objects.toString(isoTime, "");
        return t.length() >= 16 ? t.substring(11, 16) : "";
    }

    private void add(List<String> parts, String part) {
        if (!part.isEmpty()) {
            parts.add(part);
        }
    }

    private void append(StringBuilder sb, String line) {
        if (!line.isEmpty()) {
            if (!sb.isEmpty()) {
                sb.append('\n');
            }
            sb.append(line);
        }
    }

    // ---------- bảng số liệu cho LLM (khóa tiếng Việt, đã chuẩn hóa đơn vị) ----------

    public Map<String, Object> todayFacts(String place, Map<String, Object> now, Map<String, Object> today,
                                          List<Map<String, Object>> hours, List<Map<String, Object>> warnings) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("nơi", place);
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
        facts.put("ngày được hỏi", dayLabel + " (" + shortDate(day.get("date")) + ")");
        facts.put("dự báo", dayDetails(day, hours));
        putWarnings(facts, warnings);
        return facts;
    }

    public Map<String, Object> weekFacts(String place, List<Map<String, Object>> days,
                                         List<Map<String, Object>> warnings) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("nơi", place);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> d : days) {
            Map<String, Object> item = new LinkedHashMap<>();
            put(item, "ngày", shortDate(d.get("date")));
            put(item, "trạng thái", condition(d));
            put(item, "nhiệt độ thấp nhất °C", round1(d.get("tempMin")));
            put(item, "nhiệt độ cao nhất °C", round1(d.get("tempMax")));
            put(item, "khả năng mưa %", percent(d));
            put(item, "lượng mưa mm", round1(d.get("precipitationSum")));
            list.add(item);
        }
        facts.put("các ngày", list);
        putWarnings(facts, warnings);
        return facts;
    }

    private Map<String, Object> dayDetails(Map<String, Object> day, List<Map<String, Object>> hours) {
        Map<String, Object> out = new LinkedHashMap<>();
        put(out, "ngày", shortDate(day.get("date")));
        put(out, "trạng thái", condition(day));
        put(out, "nhiệt độ thấp nhất °C", round1(day.get("tempMin")));
        put(out, "nhiệt độ cao nhất °C", round1(day.get("tempMax")));
        put(out, "cảm giác như thấp nhất °C", round1(day.get("feelsLikeMin")));
        put(out, "cảm giác như cao nhất °C", round1(day.get("feelsLikeMax")));
        put(out, "khả năng mưa %", percent(day));
        put(out, "tổng lượng mưa mm", round1(day.get("precipitationSum")));
        put(out, "giờ dễ mưa", rainHours(hours, day.get("date")));
        put(out, "độ ẩm trung bình %", round(day.get("humidityAvg")));
        put(out, "gió", windFacts(day.get("windSpeedAvg"), day.get("windDirectionDominant")));
        put(out, "gió mạnh nhất m/s", round1(day.get("windSpeedMax")));
        put(out, "UV cao nhất", round1(day.get("uvIndexMax")));
        put(out, "mặt trời mọc", clock(day.get("sunrise")));
        put(out, "mặt trời lặn", clock(day.get("sunset")));
        Object thunder = day.get("thunderRisk");
        if (thunder != null && !"NONE".equals(thunder)) {
            put(out, "nguy cơ dông", thunder);
        }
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
            facts.put("cảnh báo đang hiệu lực", list.stream().limit(MAX_WARNINGS).toList());
        }
    }

    private void put(Map<String, Object> map, String key, Object value) {
        if (value != null && !(value instanceof String s && s.isBlank())) {
            map.put(key, value);
        }
    }

    private Double round1(Object value) {
        return value instanceof Number n ? Math.round(n.doubleValue() * 10) / 10.0 : null;
    }

    private boolean has(String text, String... terms) {
        for (String term : terms) {
            if (text.contains(term)) {
                return true;
            }
        }
        return false;
    }
}
