package com.weather.chatbot.component;

import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.util.TextUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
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

    // Câu giả định ("thử xem", "nếu", "giả sử"...) cho phép cách nói không có động từ tăng / giảm: "nóng hơn 5 độ", "lạnh đi 4 độ".
    private static final Pattern UP_WHATIF = Pattern.compile("\\b(?:tang|them|cong|len|hon|increase[sd]?|rises?)\\b");
    private static final Pattern DOWN_WHATIF = Pattern.compile("\\b(?:giam|bot|tru|ha(?= (?:\\d|xuong))|xuong|tut|sut|"
            + "lanh (?:hon|them|di)|ret (?:hon|di)|(?:thap|it|nhe|yeu) hon|decrease[sd]?|drops?)\\b");
    private static final Pattern MULTIPLIER = Pattern.compile("\\bgap (doi|ba|bon|ruoi)\\b");
    private static final Pattern AMOUNT_PATTERN = Pattern.compile(
            "\\d|\\b(?:mot|hai|ba|bon|nam|sau|bay|tam|chin|muoi|ruoi) (?:do|phan tram|hpa)\\b");
    private static final Pattern HALF = Pattern.compile("\\bmot nua\\b");
    private static final List<String> WHAT_IF_MARKERS =
            List.of(" thu xem ", " gia dinh ", " gia su ", " neu ", " what if ", " mo phong ", " simulate ");
    /**
     * Đơn vị khác đơn vị của thông số mô phỏng (GET /simulation/params): gió và mưa chỉnh theo % so với dự báo gốc, nhiệt độ
     * theo °C, áp suất theo hPa. Câu "gió tăng 2 km/h" không được hiểu thành +2 %.
     */
    private static final Map<String, Pattern> FOREIGN_UNITS = Map.of(
            "windSpeed", Pattern.compile("\\d\\s*(?:km\\s*/\\s*(?:h|gio)\\b|kmh\\b|m\\s*/\\s*s\\b|mps\\b|met\\s*/\\s*giay\\b|"
                    + "knots?\\b|hai ly\\b)"),
            "precipitation", Pattern.compile("\\d\\s*(?:mm|milimet)\\b"),
            "temperature", Pattern.compile("\\d\\s*(?:%|phan tram\\b|°\\s*f\\b|do f\\b)"),
            "pressure", Pattern.compile("\\d\\s*(?:%|phan tram\\b)"));
    private static final List<String> ADD_ON_MARKERS =
            List.of(" them ", " nua ", " kem ", " ngoai ra ", " bo sung ", " also ", " as well ");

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
        if (n.contains(" hom qua ") && containsAny(n, " so voi ", " khac ", " hon ", " kem ", " thay doi ", " chenh ")) {
            return Optional.of(IntentTypes.WEATHER_COMPARE_YESTERDAY);
        }
        Optional<String> hazard = namedHazard(message);
        if (hazard.isPresent()) {
            return hazard;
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

    /** Thiên tai gọi đích danh trong câu: STORMS (bão, áp thấp) hoặc FLOODS (lũ, lụt, ngập); empty nếu không nhắc. */
    public Optional<String> namedHazard(String message) {
        String n = " " + TextUtils.words(message) + " ";
        String accented = " " + TextUtils.accentedWords(message) + " ";
        boolean typedWithMarks = TextUtils.hasDiacritics(message);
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
        return Optional.empty();
    }

    /**
     * Sau khi vừa đề xuất / giải thích mô phỏng: câu hỏi về mức thay đổi / ảnh hưởng mà không nói ngày, không nói chủ đề khác
     * (thời tiết, dự báo, cảnh báo, không khí, bão, lũ) là hỏi kết quả mô phỏng ("gió thay đổi thế nào", "Hải Phòng bị ảnh hưởng thế nào"), không phải dự báo.
     */
    public boolean asksSimulationEffect(String lastIntent, String message) {
        boolean afterSimulation = IntentTypes.SIMULATION_PROPOSE.equals(lastIntent)
                || IntentTypes.SIMULATION_EXPLAIN.equals(lastIntent);
        return afterSimulation && asksAboutChange(message) && detectTimeScope(message).isEmpty()
                && extractAdjustments(message).isEmpty() && namedHazard(message).isEmpty()
                && !containsAny(" " + TextUtils.words(message) + " ", " thoi tiet ", " du bao ", " hom qua ", " canh bao ",
                        " khong khi ", " aqi ", " weather ", " forecast ", " yesterday ", " air quality ");
    }

    /**
     * Sau mô phỏng, câu không nêu mức thay đổi mới ("còn Nam Định thì sao", "độ ẩm thay đổi ra sao") là hỏi tiếp kết quả chứ
     * không phải kịch bản mới: mức cũ trong hội thoại không được tự dùng lại.
     */
    public boolean continuesSimulationResult(String lastIntent, String message) {
        return asksSimulationEffect(lastIntent, message)
                || (IntentTypes.SIMULATION_EXPLAIN.equals(lastIntent) && !statesAmount(message)
                        && !containsAny(" " + TextUtils.words(message) + " ", WHAT_IF_MARKERS.toArray(new String[0])));
    }

    /** Câu có nêu một mức cụ thể: chữ số, số viết bằng chữ kèm đơn vị, hoặc bội số ("gấp đôi", "một nửa"). */
    private boolean statesAmount(String message) {
        String words = TextUtils.words(message);
        return AMOUNT_PATTERN.matcher(words).find() || MULTIPLIER.matcher(words).find() || HALF.matcher(words).find();
    }

    /** Người dùng muốn thay đổi được duy trì suốt thời gian mô phỏng (chế độ SUSTAINED), không chỉ áp một lần lúc bắt đầu. */
    public boolean asksSustained(String message) {
        // "suốt" đứng một mình không đủ ("trong suốt 48 giờ" thường chỉ là thời lượng): chỉ nhận khi nói rõ cả quá trình.
        return containsAny(" " + TextUtils.words(message) + " ", " duy tri ", " lien tuc ", " giu nguyen ",
                " suot thoi gian ", " suot qua trinh ", " suot ca ", " sustained ", " throughout the ");
    }

    /** Câu hỏi về mức thay đổi / chênh lệch ("gió và độ ẩm thay đổi như nào", "kết quả ra sao"). */
    public boolean asksAboutChange(String message) {
        return containsAny(" " + TextUtils.words(message) + " ", " thay doi ", " chenh ", " khac ", " so voi ",
                " ket qua ", " anh huong ", " tang bao nhieu ", " giam bao nhieu ");
    }

    /** Chào hỏi, cảm ơn, hỏi chatbot làm được gì: đáp bằng phần giới thiệu. Câu khác ngoài phạm vi thì từ chối. */
    public boolean isSmallTalk(String message) {
        String n = " " + TextUtils.words(message) + " ";
        return containsAny(n, " chao ", " xin chao ", " hello ", " hi ", " hey ", " alo ", " cam on ", " thanks ",
                " thank you ", " tam biet ", " bye ", " ban la ai ", " ban lam duoc gi ", " lam duoc gi ", " giup gi ",
                " huong dan ", " help ");
    }

    /** "Cảm ơn" / "thanks". */
    public boolean isThanks(String message) {
        return containsAny(" " + TextUtils.words(message) + " ", " cam on ", " thanks ", " thank you ", " thank ");
    }

    /** Tên vùng / miền ("miền Bắc", "Tây Nguyên", "cả nước"): chatbot chỉ tra / mô phỏng theo tỉnh. */
    public boolean isRegionName(String text) {
        String n = " " + TextUtils.words(text) + " ";
        return containsAny(n, " mien bac ", " mien trung ", " mien nam ", " mien tay ", " bac bo ", " trung bo ", " nam bo ",
                " tay bac ", " dong bac ", " tay nguyen ", " dong bang song hong ", " dong bang song cuu long ",
                " duyen hai ", " ca nuoc ", " viet nam ", " bien dong ");
    }

    /** Số ngày được hỏi ("3 ngày tới" -> 3); empty nếu câu không nói. */
    public Optional<Integer> extractDays(String message) {
        Matcher days = DAYS_PATTERN.matcher(" " + TextUtils.words(message) + " ");
        return days.find() ? Optional.of(Integer.parseInt(days.group(1))) : Optional.empty();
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
        boolean whatIf = containsAny(" " + TextUtils.words(message) + " ", WHAT_IF_MARKERS.toArray(new String[0]));
        boolean cloudWord = cloudWordAllowed(message);
        Pattern upPattern = whatIf ? UP_WHATIF : UP_PATTERN;
        Pattern downPattern = whatIf ? DOWN_WHATIF : DOWN_PATTERN;
        n = DAYS_PATTERN.matcher(HOURS_PATTERN.matcher(n).replaceAll(" ")).replaceAll(" ").replace("pm2.5", " ");
        for (String clause : CLAUSE_SPLIT.split(n)) {
            Matcher value = VALUE_PATTERN.matcher(clause);
            boolean hasValue = value.find();
            boolean down = (hasValue && "-".equals(value.group(1))) || downPattern.matcher(clause).find();
            boolean up = (hasValue && "+".equals(value.group(1))) || upPattern.matcher(clause).find();
            Double multiplier = multiplierOf(clause, down);
            if (!hasValue && multiplier == null) {
                continue;
            }
            String key = parameterOf(clause, hasValue ? value.group(2) : "", cloudWord);
            if (multiplier != null) {
                // "mưa gấp đôi", "gió giảm một nửa": chỉ áp cho đại lượng tính theo phần trăm so với gốc.
                if ("precipitation".equals(key) || "windSpeed".equals(key)) {
                    out.put(key, multiplier);
                }
                continue;
            }
            if (!up && !down) {
                continue;
            }
            if (key != null) {
                double v = Double.parseDouble(value.group(2).replace(',', '.'));
                out.put(key, down ? -v : v);
            }
        }
        return out;
    }

    /**
     * Thông số mô phỏng mà câu nói kèm đơn vị khác đơn vị của simulation-service (vd. "tăng tốc độ gió 2 km/h" trong khi gió
     * chỉnh theo %); empty nếu không có. Khi đó chatbot hỏi lại thay vì tự hiểu con số theo đơn vị khác.
     */
    public Optional<String> foreignUnit(String message) {
        String n = DAYS_PATTERN.matcher(HOURS_PATTERN.matcher(TextUtils.normalize(message)).replaceAll(" ")).replaceAll(" ");
        boolean cloudWord = cloudWordAllowed(message);
        for (String clause : CLAUSE_SPLIT.split(n)) {
            Matcher value = VALUE_PATTERN.matcher(clause);
            String key = parameterOf(clause, value.find() ? value.group(2) : "", cloudWord);
            Pattern unit = key == null ? null : FOREIGN_UNITS.get(key);
            if (unit != null && unit.matcher(clause).find()) {
                return Optional.of(key);
            }
        }
        return Optional.empty();
    }

    /** Câu hỏi về lạnh / rét (kể cả áo ấm): đối chiếu với tiêu chí rét hại của QĐ 18/2021 (MeteoStandards.notMet). */
    public boolean asksCold(String message) {
        return containsAny(" " + TextUtils.accentedWords(message) + " ", " lạnh ", " rét ", " áo ấm ", " áo khoác ")
                || containsAny(" " + TextUtils.words(message) + " ", " ret hai ", " ao am ", " ao khoac ");
    }

    /** Câu hỏi về nóng: đối chiếu với tiêu chí nắng nóng của QĐ 18/2021 (MeteoStandards.notMet). */
    public boolean asksHeat(String message) {
        return (" " + TextUtils.accentedWords(message) + " ").contains(" nóng ")
                || (" " + TextUtils.words(message) + " ").contains(" nang nong ");
    }

    /** Câu so sánh / tìm cực trị ("hơn", "nhất", "so với"): là câu hỏi về chênh lệch số, không cần tiêu chuẩn để trả lời. */
    public boolean isComparative(String message) {
        return containsAny(" " + TextUtils.words(message) + " ", " hon ", " nhat ", " so voi ", " so sanh ", " than ", " compared ",
                " compare ");
    }

    /**
     * So sánh giữa các ngày dự báo: "mai có lạnh hơn nay không" (ngày mai với hôm nay), "ngày kia có mưa nhiều hơn mai không",
     * "tuần này ngày nào lạnh nhất" (cực trị trong các ngày). days: các ngày được nhắc (0 = hôm nay, 1 = mai, 2 = ngày kia), theo
     * thứ tự cần so; rỗng khi tìm cực trị. Câu nhắc "hôm qua" để luồng so với hôm qua (service2) xử lý.
     */
    public Optional<DayComparison> dayComparison(String message) {
        String w = " " + TextUtils.words(message) + " ";
        String a = " " + TextUtils.accentedWords(message) + " ";
        if (w.contains(" hom qua ") || w.contains(" yesterday ")) {
            return Optional.empty();
        }
        CompareMetric metric = compareMetric(message, w, a);
        if (metric == null) {
            return Optional.empty();
        }
        if (w.contains(" nhat ") && containsAny(w, " ngay nao ", " hom nao ", " which day ")) {
            return Optional.of(new DayComparison(metric, List.of()));
        }
        if (!containsAny(w, " hon ", " so voi ", " than ", " compared ")) {
            return Optional.empty();
        }
        // Ngày được nhắc theo thứ tự xuất hiện trong câu ("mai ... hơn nay" -> mai, hôm nay).
        Map<Integer, Integer> at = new TreeMap<>();
        mark(at, w, 0, " hom nay ", " nay ", " today ");
        mark(at, w, 2, " ngay kia ", " ngay mot ", " day after tomorrow ");
        mark(at, w.replace(" ngay kia ", "          ").replace(" day after tomorrow ", "                      "), 1,
                " ngay mai ", " mai ", " tomorrow ");
        List<Integer> days = new ArrayList<>(new LinkedHashSet<>(at.values()));
        if (days.size() == 1 && days.get(0) != 0) {
            days.add(0);   // "mai có lạnh hơn không": so với hôm nay
        }
        return days.size() >= 2 ? Optional.of(new DayComparison(metric, List.of(days.get(0), days.get(1))))
                : Optional.empty();
    }

    /**
     * So sánh giữa hai nơi: "Hà Nội có lạnh hơn Đà Nẵng không", "so sánh thời tiết Huế và Đà Nẵng ngày mai". Trả về các đại
     * lượng cần so; câu "so sánh thời tiết" không nói đại lượng thì so cả nhiệt độ, mưa, gió. Rỗng nếu câu không phải câu so
     * sánh, hoặc nhắc "hôm qua" (luồng so với hôm qua xử lý). Câu có nhắc hai nơi hay không do nơi gọi kiểm tra.
     */
    public List<CompareMetric> placeComparison(String message) {
        String w = " " + TextUtils.words(message) + " ";
        String a = " " + TextUtils.accentedWords(message) + " ";
        if (w.contains(" hom qua ") || w.contains(" yesterday ")) {
            return List.of();
        }
        boolean asksCompare = containsAny(w, " so sanh ", " compare ");
        if (!asksCompare && !containsAny(w, " hon ", " so voi ", " than ", " compared ")) {
            return List.of();
        }
        CompareMetric metric = compareMetric(message, w, a);
        if (metric != null) {
            return List.of(metric);
        }
        return asksCompare ? List.of(CompareMetric.values()) : List.of();
    }

    /** Đại lượng được hỏi trong câu so sánh ("lạnh / nóng" là nhiệt độ, "mưa", "gió"); null nếu không nói. */
    private CompareMetric compareMetric(String message, String w, String a) {
        return containsAny(a, " lạnh ", " rét ", " nóng ", " ấm ", " mát ")
                || containsAny(w, " nhiet do ", " nhiet ", " temperature ", " colder ", " warmer ", " hotter ")
                || (!TextUtils.hasDiacritics(message) && containsAny(w, " lanh ", " ret ", " nong "))
                ? CompareMetric.TEMPERATURE
                : containsAny(w, " mua ", " rain ", " rainier ") ? CompareMetric.RAIN
                : a.contains(" gió ") || containsAny(w, " toc do gio ", " wind ", " windier ") ? CompareMetric.WIND
                : null;
    }

    /** Ghi vị trí xuất hiện đầu tiên của ngày offset (nếu có) vào at (vị trí -> ngày). */
    private static void mark(Map<Integer, Integer> at, String text, int offset, String... phrases) {
        int first = -1;
        for (String p : phrases) {
            int i = text.indexOf(p);
            if (i >= 0 && (first < 0 || i < first)) {
                first = i;
            }
        }
        if (first >= 0) {
            at.put(first, offset);
        }
    }

    /** Đại lượng được so giữa các ngày. */
    public enum CompareMetric {
        TEMPERATURE,
        RAIN,
        WIND
    }

    /** days: 2 ngày cần so (0 = hôm nay, 1 = mai, 2 = ngày kia); rỗng = tìm ngày cao / thấp nhất trong các ngày dự báo. */
    public record DayComparison(CompareMetric metric, List<Integer> days) {
    }

    /** Câu bổ sung vào kịch bản đang chờ xác nhận: "thêm tăng gió 20%", "tăng mưa 10% nữa", "kèm giảm áp suất 2 hPa". */
    public boolean addsToScenario(String message) {
        return containsAny(" " + TextUtils.words(message) + " ", ADD_ON_MARKERS.toArray(new String[0]));
    }

    /** Mức thay đổi theo phần trăm của cách nói bội số: gấp đôi = +100, gấp ba = +200, một nửa = -50; null nếu không có. */
    private Double multiplierOf(String clause, boolean down) {
        if (HALF.matcher(clause).find()) {
            return -50.0;
        }
        Matcher m = MULTIPLIER.matcher(clause);
        if (!m.find()) {
            return null;
        }
        double times = switch (m.group(1)) {
            case "doi" -> 2;
            case "ba" -> 3;
            case "bon" -> 4;
            default -> 1.5;
        };
        double percent = down ? -(1 - 1 / times) * 100 : (times - 1) * 100;
        return Math.round(percent * 10) / 10.0;
    }

    /** "mây" chỉ tính là thông số khi gõ có dấu đúng chữ "mây"; không dấu thì "may" lẫn với "mấy" nên bỏ qua. */
    private boolean cloudWordAllowed(String message) {
        if (TextUtils.hasDiacritics(message)) {
            return (" " + TextUtils.accentedWords(message) + " ").contains(" mây ");
        }
        // Không dấu: chỉ tin "may" là mây khi đi liền động từ / danh từ của thông số ("giảm may", "lượng may").
        return containsAny(" " + TextUtils.words(message) + " ", " giam may ", " tang may ", " luong may ", " do may ",
                " phu may ", " may tang ", " may giam ", " bot may ");
    }

    /** Câu có nhắc tới đại lượng nào của mô phỏng (nhiệt độ, độ ẩm, mưa, gió, áp suất, mây) không. */
    public boolean mentionsParameter(String message) {
        for (String key : SimulationKeys.ALL) {
            if (mentionsParameter(key, message)) {
                return true;
            }
        }
        return false;
    }

    /** Câu có nhắc tới đại lượng của thông số key không. */
    public boolean mentionsParameter(String key, String message) {
        String words = " " + TextUtils.words(message) + " ";
        return switch (key) {
            case "temperature" -> containsAny(words, " nhiet do ", " nhiet ", " nong ", " lanh ", " ret ", " do ", " temperature ")
                    || message.contains("°");
            case "humidity" -> containsAny(words, " do am ", " humidity ", " am ");
            case "precipitation" -> containsAny(words, " mua ", " rain ", " precipitation ");
            case "windSpeed" -> containsAny(words, " gio ", " wind ");
            case "pressure" -> containsAny(words, " ap suat ", " khi ap ", " hpa ", " pressure ");
            case "cloudCover" -> cloudWordAllowed(message) || containsAny(words, " cloud ");
            default -> false;
        };
    }

    private String parameterOf(String clause, String number, boolean cloudWord) {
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
        if ((cloudWord && words.contains(" may ")) || words.contains(" cloud ")) {
            return "cloudCover";
        }
        if (containsAny(words, " mua ", " rain ", " precipitation ")) {
            return "precipitation";
        }
        if (containsAny(words, " gio ", " wind ")) {
            return "windSpeed";
        }
        // "tăng 2 độ" / "+2°C" không nói đại lượng thì là nhiệt độ.
        return number.isEmpty() ? null : Pattern.compile(Pattern.quote(number) + "\\s*(?:do\\b|°)").matcher(clause).find() ? "temperature" : null;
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

        // Phiên theo đợt thời tiết có thật lấy diễn biến thực tế làm nền.
        String baseLabel = session.get("event") == null ? "gốc" : "thực tế";
        for (int idx : checkpoints) {
            Map<String, Object> h = hours.get(idx);
            Map<String, Object> base = asMap(h.get("baseline"));
            Map<String, Object> pred = asMap(h.get("predicted"));

            double tempDelta = delta(pred.get("temp"), base.get("temp"));
            double humDelta = delta(pred.get("humidity"), base.get("humidity"));
            double rainDelta = delta(pred.get("precipitation"), base.get("precipitation"));
            double windDelta = delta(pred.get("windSpeed"), base.get("windSpeed"));

            sb.append(String.format(Locale.US,
                    "- +%dh: nhiệt độ %+.2f°C (" + baseLabel + " %.1f → mô phỏng %.1f°C), độ ẩm %+.1f%%, mưa %+.2f mm/h, gió %+.2f m/s%n",
                    idx + 1,
                    tempDelta,
                    num(base.get("temp")),
                    num(pred.get("temp")),
                    humDelta,
                    rainDelta,
                    windDelta));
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

    /** Khóa thông số mô phỏng (khớp GET /simulation/params). */
    static final class SimulationKeys {
        static final List<String> ALL = List.of("temperature", "humidity", "precipitation", "windSpeed", "pressure", "cloudCover");

        private SimulationKeys() {
        }
    }

    public enum TimeScope {
        TODAY,
        TOMORROW,
        DAY_AFTER_TOMORROW,
        MULTI_DAY
    }
}
