package com.weather.chatbot.component;

import com.weather.chatbot.client.WeatherPlatformClient;
import com.weather.chatbot.constant.ChatRoles;
import com.weather.chatbot.constant.ExplainTexts;
import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.constant.SimulationModes;
import com.weather.chatbot.model.ChatConversation;
import com.weather.chatbot.model.ChatMessage;
import com.weather.chatbot.model.PendingSimulationAction;
import com.weather.chatbot.util.TextUtils;
import com.weather.security.jwt.JwtUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import static com.weather.chatbot.util.ValueUtils.number;
import static com.weather.chatbot.util.ValueUtils.stringOr;

/**
 * Luồng dự phòng của chatbot khi agent không dùng được: hiểu câu hỏi bằng agent cục bộ ({@link LocalAgent}) hoặc từ khóa
 * (+ Ollama), lấy số liệu thật rồi trả câu mẫu hoặc câu LLM viết lại từ bảng số liệu.
 */
@Component
@RequiredArgsConstructor
public class RuleBasedResponder {

    private static final int DEFAULT_FORECAST_HOURS = 48;
    private static final int DEFAULT_FORECAST_DAYS = 7;
    private static final int MAX_FORECAST_DAYS = 10;
    /** Cụm thời lượng ("48 giờ", "3 ngày"): bỏ trước khi tìm tên thông số ("giờ" bỏ dấu trùng "gió"). */
    private static final Pattern TIMING = Pattern.compile(
            "\\d+\\s*(?:giờ|gio|tiếng|tieng|h|ngày|ngay)\\b", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);
    /** Câu hỏi về cả nước (không cần tỉnh). */
    private static final List<String> NATIONWIDE = List.of(IntentTypes.ADVISORIES, IntentTypes.STORMS, IntentTypes.FLOODS);
    /** Tên ngày theo khoảng cách tới hôm nay (0 = hôm nay, 1 = mai, 2 = ngày kia). */
    private static final List<String> DAY_LABELS = List.of("chat.reply.today", "chat.reply.tomorrow", "chat.reply.dayAfter");
    /** Khóa metadata: số giờ mô phỏng vừa bị từ chối (không nhớ cho lượt sau). */
    public static final String REJECTED_HOURS = "rejectedHours";
    /** Khóa metadata: thông số mô phỏng vừa bị từ chối vì đơn vị khác đơn vị của simulation-service (không nhớ cho lượt sau). */
    public static final String REJECTED_UNIT = "rejectedUnit";

    private final WeatherPlatformClient platformClient;
    private final IntentFallbackParser parser;
    private final QueryUnderstanding understanding;
    private final ReplyComposer composer;
    private final WeatherReplyBuilder weatherReply;
    private final AnswerWriter answerWriter;
    private final FactSheetBuilder factSheets;
    private final PlaceResolver placeResolver;
    private final SimulationProposer proposer;
    private final PlatformData platformData;
    private final UnsupportedTerms unsupportedTerms;
    private final LocalAgent localAgent;
    private final MeteoStandards standards;
    private final ProvinceGazetteer gazetteer;

    /** Câu trả lời, metadata, thẻ mô phỏng chờ xác nhận (nếu có) và ý định đã hiểu. */
    public record Outcome(String content, Map<String, Object> metadata, PendingSimulationAction pendingAction, String intent) {
    }

    /**
     * Hiểu câu hỏi (agent cục bộ trên Ollama nếu có, không thì từ khóa + Ollama), trả lời và cập nhật ngữ cảnh hội thoại (địa
     * điểm, ý định, thông số) trong {@code conversation}. {@code history}: các tin nhắn trước câu này.
     */
    public Outcome respond(JwtUserPrincipal user, String bearerToken, ChatConversation conversation,
                           List<ChatMessage> history, String message, String locale) {
        Optional<Outcome> places = comparePlacesIfAsked(conversation, message, bearerToken, locale);
        if (places.isPresent()) {
            return places.get();
        }
        Optional<LocalAgent.Reading> local = localAgent.read(history, message, conversation.getLastIntent(), locale);
        // Agent hỏi lại tỉnh trong khi hội thoại đã có địa điểm ("cuối tuần này" sau khi hỏi Đà Nẵng) hoặc câu hỏi không cần
        // tỉnh ("có bão không"): đọc sai, để luồng luật (từ khóa + ngữ cảnh) xử lý.
        if (local.isPresent() && LocalAgent.ASK_PLACE.equals(local.get().replyKey())
                && (conversation.getLastRegionCode() != null || parser.detectIntent(message)
                .filter(i -> NATIONWIDE.contains(i)).isPresent())) {
            local = Optional.empty();
        }
        if (local.isPresent() && local.get().replyKey() != null) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("understoodBy", LocalAgent.UNDERSTOOD_BY);
            metadata.put("writtenBy", "TEMPLATE");
            return new Outcome(composer.text(local.get().replyKey(), locale), metadata, null, IntentTypes.GENERAL_HELP);
        }
        QueryUnderstanding.ParsedQuery parsed = local.map(LocalAgent.Reading::parsed)
                .orElseGet(() -> understanding.understand(message, contextOf(conversation)));
        parsed = withPendingCard(parsed, history, message);
        ProvinceGazetteer.Place said = resolvePlace(parsed, bearerToken);
        AssistantBuildResult built = buildAssistantReply(user, bearerToken, parsed, said, conversation, message, locale);
        remember(conversation, parsed, said);
        return new Outcome(built.content(), built.metadata(), built.pendingAction(), parsed.intent());
    }

    /**
     * "Hà Nội có lạnh hơn Đà Nẵng không", "so sánh thời tiết Huế và Đà Nẵng": câu so sánh nhắc từ hai tỉnh trở lên thì so hai
     * tỉnh đầu bằng luồng luật (agent cục bộ chỉ chọn được một nơi). Câu về mô phỏng không thuộc trường hợp này.
     */
    private Optional<Outcome> comparePlacesIfAsked(ChatConversation conversation, String message, String bearerToken,
                                                   String locale) {
        List<IntentFallbackParser.CompareMetric> metrics = parser.placeComparison(message);
        if (metrics.isEmpty() || parser.detectIntent(message).filter(i -> i.startsWith("SIMULATION")).isPresent()) {
            return Optional.empty();
        }
        List<ProvinceGazetteer.Place> places = gazetteer.placesIn(message);
        if (places.size() < 2) {
            return Optional.empty();
        }
        // Câu không nói ngày thì theo ngày của lượt trước ("mai Hà Nội thế nào" -> "có lạnh hơn Đà Nẵng không"), mặc định hôm nay.
        IntentFallbackParser.TimeScope scope = parser.detectTimeScope(message).orElse(
                conversation.getLastTimeScope() == null ? null
                        : IntentFallbackParser.TimeScope.valueOf(conversation.getLastTimeScope()));
        QueryUnderstanding.ParsedQuery parsed = new QueryUnderstanding.ParsedQuery(IntentTypes.WEATHER_FORECAST_DAILY, scope,
                places.get(0), null, null, null, Map.of(), "KEYWORD", false);
        AssistantBuildResult built = handlePlaceComparison(metrics, places.get(0), places.get(1), parsed, message,
                bearerToken, locale);
        remember(conversation, parsed, places.get(0));
        return Optional.of(new Outcome(built.content(), built.metadata(), null, parsed.intent()));
    }

    /**
     * "Thêm tăng gió 20%" khi thẻ mô phỏng gần nhất còn chờ xác nhận: giữ các thay đổi, thời lượng, cách áp và khu vực của thẻ
     * đó, thêm (hoặc thay) mức vừa nói. Câu nêu khu vực khác thì là kịch bản mới.
     */
    private QueryUnderstanding.ParsedQuery withPendingCard(QueryUnderstanding.ParsedQuery parsed, List<ChatMessage> history,
                                                           String message) {
        if (!IntentTypes.SIMULATION_PROPOSE.equals(parsed.intent())) {
            return parsed;
        }
        // "48 giờ" / "duy trì luôn" ngay sau thẻ đang chờ: chỉ đổi thời lượng / cách áp của thẻ đó.
        boolean onlyTiming = parsed.adjustments().isEmpty()
                && !parser.mentionsParameter(TIMING.matcher(message).replaceAll(" "))
                && (parser.extractHours(message).isPresent() || parser.asksSustained(message))
                && lastAssistantHasCard(history);
        if (!onlyTiming && (parsed.adjustments().isEmpty() || !parser.addsToScenario(message))) {
            return parsed;
        }
        PendingSimulationAction card = lastPendingCard(history);
        if (card == null || card.getModifications() == null || card.getRegionCode() == null) {
            return parsed;
        }
        // Câu chỉ nói thời lượng: phần chữ còn lại ("48 giờ") không phải địa danh.
        String saidPlace = parsed.place() != null ? parsed.place().name() : onlyTiming ? null : parsed.placeText();
        if (saidPlace != null && !TextUtils.words(saidPlace).equals(TextUtils.words(card.getRegionName()))) {
            return parsed;
        }
        Map<String, Double> merged = new LinkedHashMap<>();
        card.getModifications().forEach((key, value) -> {
            if (value instanceof Number n) {
                merged.put(key, n.doubleValue());
            }
        });
        merged.putAll(parsed.adjustments());
        Integer hours = parsed.hours() != null ? parsed.hours() : parser.extractHours(message).orElse(null);
        return new QueryUnderstanding.ParsedQuery(parsed.intent(), parsed.timeScope(),
                new ProvinceGazetteer.Place(card.getRegionCode(), card.getRegionCode(), card.getRegionName()), null,
                parsed.sessionId(), hours != null ? hours : card.getHorizonHours(), merged,
                parsed.understoodBy(), parsed.sustained() || SimulationModes.SUSTAINED.equals(card.getMode()));
    }

    /** Tin nhắn trả lời gần nhất của bot là thẻ mô phỏng đang chờ xác nhận. */
    private static boolean lastAssistantHasCard(List<ChatMessage> history) {
        for (int i = history.size() - 1; i >= 0; i--) {
            if (ChatRoles.ASSISTANT.equals(history.get(i).getRole())) {
                PendingSimulationAction card = history.get(i).getPendingAction();
                return card != null && ChatRoles.ACTION_PENDING.equals(card.getStatus());
            }
        }
        return false;
    }

    /** Thẻ mô phỏng của tin nhắn gần nhất có thẻ, nếu thẻ đó còn chờ xác nhận; null nếu không có. */
    private static PendingSimulationAction lastPendingCard(List<ChatMessage> history) {
        for (int i = history.size() - 1; i >= 0; i--) {
            PendingSimulationAction card = history.get(i).getPendingAction();
            if (card != null) {
                return ChatRoles.ACTION_PENDING.equals(card.getStatus()) ? card : null;
            }
        }
        return null;
    }

    private QueryUnderstanding.Context contextOf(ChatConversation c) {
        return new QueryUnderstanding.Context(c.getLastIntent(),
                c.getLastTimeScope() == null ? null : IntentFallbackParser.TimeScope.valueOf(c.getLastTimeScope()),
                c.getLastAdjustments(), c.getLastHours(), c.getLastSustained());
    }

    private void remember(ChatConversation c, QueryUnderstanding.ParsedQuery parsed, ProvinceGazetteer.Place said) {
        if (said != null) {
            c.setLastRegionCode(said.code());
            c.setLastProvinceCode(said.provinceCode());
            c.setLastRegionName(said.name());
        }
        if (IntentTypes.GENERAL_HELP.equals(parsed.intent())) {
            return;
        }
        c.setLastIntent(parsed.intent());
        c.setLastTimeScope(parsed.timeScope() == null ? null : parsed.timeScope().name());
        c.setLastAdjustments(parsed.adjustments().isEmpty() ? null : parsed.adjustments());
        c.setLastHours(parsed.hours());
        c.setLastSustained(parsed.sustained() ? Boolean.TRUE : null);
    }

    /** Địa điểm nói trong câu này: tỉnh nhận ra sẵn, hoặc tra service2 theo địa danh; null nếu không có. */
    private ProvinceGazetteer.Place resolvePlace(QueryUnderstanding.ParsedQuery parsed, String bearerToken) {
        if (parsed.place() != null || parsed.placeText() == null) {
            return parsed.place();
        }
        return placeResolver.resolve(parsed.placeText(), bearerToken).orElse(null);
    }

    private AssistantBuildResult buildAssistantReply(JwtUserPrincipal user,
                                                     String bearerToken,
                                                     QueryUnderstanding.ParsedQuery parsed,
                                                     ProvinceGazetteer.Place said,
                                                     ChatConversation conversation,
                                                     String message,
                                                     String locale) {
        // Câu không nói địa điểm thì dùng địa điểm của lượt trước (chỉ cho câu hỏi gắn với một nơi).
        ProvinceGazetteer.Place place = said != null || parsed.placeText() != null || conversation.getLastRegionCode() == null
                ? said
                : new ProvinceGazetteer.Place(conversation.getLastRegionCode(), conversation.getLastProvinceCode(),
                        conversation.getLastRegionName());
        return switch (parsed.intent()) {
            case IntentTypes.WEATHER_FORECAST_HOURLY, IntentTypes.WEATHER_FORECAST_DAILY, IntentTypes.WEATHER_CURRENT ->
                    place == null ? askPlace(parsed, locale) : handleWeather(parsed, place, message, bearerToken, locale);
            // "Ngày nào mưa nhiều nhất" / "mai có lạnh hơn nay không" không nhắc hôm qua: so các ngày dự báo.
            case IntentTypes.WEATHER_COMPARE_YESTERDAY -> place == null ? askPlace(parsed, locale)
                    : parser.dayComparison(message).isPresent() ? handleWeather(parsed, place, message, bearerToken, locale)
                    : handleCompareYesterday(parsed, place, message, bearerToken, locale);
            case IntentTypes.AIR_QUALITY ->
                    place == null ? askPlace(parsed, locale) : handleAirQuality(parsed, place, message, bearerToken, locale);
            case IntentTypes.ADVISORIES, IntentTypes.STORMS, IntentTypes.FLOODS ->
                    handleHazard(parsed, said, message, bearerToken, locale);
            case IntentTypes.SIMULATION_PROPOSE ->
                    handleSimulationProposal(user, parsed, place, message, bearerToken, locale);
            case IntentTypes.SIMULATION_EXPLAIN ->
                    handleSimulationExplain(parsed, said, message, bearerToken, locale);
            // Khái niệm thời tiết chưa có tiêu chuẩn ("có nồm không") vẫn là câu hỏi thời tiết: trả số liệu kèm câu nói rõ không kết luận.
            default -> unsupportedTerms.find(message).isPresent()
                    ? (place == null ? askPlace(parsed, locale) : handleWeather(parsed, place, message, bearerToken, locale))
                    : reply(composer.text(parser.isThanks(message) ? "chat.reply.thanks"
                            : parser.isSmallTalk(message) ? "chat.reply.help" : "chat.reply.offTopic", locale), parsed, null);
        };
    }

    private AssistantBuildResult askPlace(QueryUnderstanding.ParsedQuery parsed, String locale) {
        String text = parsed.placeText() == null
                ? composer.text("chat.reply.askPlace", locale)
                : parser.isRegionName(parsed.placeText())
                ? composer.text("chat.reply.regionUnsupported", locale, parsed.placeText())
                : composer.text("chat.reply.placeNotFound", locale, parsed.placeText());
        return reply(text, parsed, null);
    }

    private AssistantBuildResult reply(String content, QueryUnderstanding.ParsedQuery parsed,
                                       ProvinceGazetteer.Place place) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("understoodBy", parsed.understoodBy());
        if (place != null) {
            metadata.put("regionCode", place.code());
            metadata.put("regionName", place.name());
        }
        return new AssistantBuildResult(content, metadata, null);
    }

    /** Nhờ LLM viết câu trả lời từ bảng số liệu; không dùng được thì trả câu mẫu (fallback). */
    private AssistantBuildResult answer(String question, Map<String, Object> facts, String fallback,
                                        QueryUnderstanding.ParsedQuery parsed, ProvinceGazetteer.Place place,
                                        String locale, String hint) {
        AnswerWriter.Written written = answerWriter.write(question, facts, fallback, locale, hint);
        String text = written.text();
        // Câu mẫu không tự trả lời được câu hỏi về khái niệm chưa có tiêu chuẩn: nói rõ là không kết luận, chỉ nêu số liệu.
        // Câu hỏi về kết quả mô phỏng ("lạnh đi bao nhiêu") hay câu so sánh ("mai có lạnh hơn nay không") là hỏi chênh lệch
        // số, trả lời được bằng số liệu: không cần câu này.
        if (!written.byLlm() && !IntentTypes.SIMULATION_EXPLAIN.equals(parsed.intent()) && !parser.isComparative(question)) {
            text = unsupportedTerms.find(question)
                    .map(term -> composer.text("chat.reply.noStandard", locale, term) + "\n" + fallback)
                    .orElse(text);
        }
        AssistantBuildResult result = reply(text, parsed, place);
        result.metadata().put("writtenBy", written.byLlm() ? "LLM" : "TEMPLATE");
        return result;
    }

    private AssistantBuildResult handleWeather(QueryUnderstanding.ParsedQuery parsed,
                                               ProvinceGazetteer.Place place,
                                               String message,
                                               String bearerToken,
                                               String locale) {
        Optional<IntentFallbackParser.DayComparison> comparison = parser.dayComparison(message)
                .filter(c -> !comparesPlaces(message, place));
        if (comparison.isPresent()) {
            return handleDayComparison(comparison.get(), parsed, place, message, bearerToken, locale);
        }
        IntentFallbackParser.TimeScope scope = parsed.timeScope();
        boolean today = scope == null || scope == IntentFallbackParser.TimeScope.TODAY;
        boolean multiDay = scope == IntentFallbackParser.TimeScope.MULTI_DAY;
        // "Dự báo 10 ngày tới": service2 có tối đa 10 ngày.
        Integer daysWanted = multiDay ? parser.extractDays(message).orElse(null) : null;
        List<Map<String, Object>> days = composer.list(platformClient.getDailyForecast(place.code(),
                daysWanted != null && daysWanted > DEFAULT_FORECAST_DAYS ? MAX_FORECAST_DAYS : DEFAULT_FORECAST_DAYS,
                bearerToken).get("items"));
        List<Map<String, Object>> hours = multiDay ? List.of() : composer.list(
                platformClient.getHourlyForecast(place.code(), DEFAULT_FORECAST_HOURS, bearerToken).get("items"));
        int offset = today ? 0 : scope == IntentFallbackParser.TimeScope.TOMORROW ? 1 : 2;
        if (today ? hours.isEmpty() : days.isEmpty() || (!multiDay && days.size() <= offset)) {
            return reply(composer.text("chat.reply.noData", locale, place.name()), parsed, place);
        }

        Map<String, Object> day = multiDay || days.size() <= offset ? Map.of() : days.get(offset);
        List<Map<String, Object>> shown = multiDay ? weatherReply.daysAsked(message, days) : List.of(day);
        List<Map<String, Object>> warnings = platformData.warningsFor(place, shown, bearerToken);
        String text;
        Map<String, Object> facts;
        String dayKey = offset == 1 ? "chat.reply.tomorrow" : "chat.reply.dayAfter";
        if (multiDay) {
            text = weatherReply.week(place.name(), shown, warnings, locale);
            facts = weatherReply.weekFacts(place.name(), shown, warnings);
            if (daysWanted != null && daysWanted > shown.size()) {
                text = text + "\n" + composer.text("chat.reply.maxDays", locale, shown.size());
            }
        } else if (today) {
            Map<String, Object> now = hours.stream()
                    .filter(i -> Boolean.TRUE.equals(i.get("isCurrent"))).findFirst().orElse(hours.get(0));
            text = weatherReply.today(place.name(), now, day, hours, warnings, locale);
            facts = weatherReply.todayFacts(place.name(), now, day, hours, warnings);
        } else {
            text = weatherReply.day(place.name(), dayKey, day, hours, warnings, locale);
            facts = weatherReply.dayFacts(place.name(), composer.text(dayKey, "vi"), day, hours, warnings);
        }
        // Hỏi "lạnh / rét / nóng" một ngày: nói rõ ngày đó chưa đạt tiêu chí rét hại / nắng nóng của QĐ 18/2021 (nếu chưa đạt).
        List<MeteoStandards.Finding> notMet = multiDay ? List.of() : standards.notMet(parser.asksCold(message),
                parser.asksHeat(message), number(day, "tempMax"), number(day, "tempMean"));
        if (!notMet.isEmpty()) {
            StringBuilder sb = new StringBuilder(text);
            facts = new LinkedHashMap<>(facts);
            for (int i = 0; i < notMet.size(); i++) {
                sb.append('\n').append(composer.text(notMet.get(i).key(), locale, notMet.get(i).args()));
                facts.put("đối chiếu tiêu chuẩn " + (i + 1), notMet.get(i).fact());
            }
            text = sb.toString();
        }
        return answer(message, facts, text, parsed, place, locale, null);
    }

    /** "Hà Nội có lạnh hơn Đà Nẵng không": so hai nơi (comparePlacesIfAsked), không phải so hai ngày của một nơi. */
    private boolean comparesPlaces(String message, ProvinceGazetteer.Place place) {
        return gazetteer.provinceCodesIn(message).stream().anyMatch(code -> !code.equals(place.provinceCode()));
    }

    /** So sánh nhiệt độ / mưa / gió giữa hai ngày, hoặc ngày cao / thấp nhất trong các ngày dự báo. Chỉ nêu chênh lệch số. */
    private AssistantBuildResult handleDayComparison(IntentFallbackParser.DayComparison comparison,
                                                     QueryUnderstanding.ParsedQuery parsed,
                                                     ProvinceGazetteer.Place place,
                                                     String message,
                                                     String bearerToken,
                                                     String locale) {
        List<Map<String, Object>> days = composer.list(
                platformClient.getDailyForecast(place.code(), DEFAULT_FORECAST_DAYS, bearerToken).get("items"));
        if (comparison.days().isEmpty()) {
            List<Map<String, Object>> shown = weatherReply.daysAsked(message, days);
            if (shown.isEmpty()) {
                return reply(composer.text("chat.reply.noData", locale, place.name()), parsed, place);
            }
            return answer(message, weatherReply.compareFacts(place.name(), comparison.metric(), List.of(), shown),
                    weatherReply.extremeDays(place.name(), comparison.metric(), shown, locale), parsed, place, locale, null);
        }
        int a = comparison.days().get(0);
        int b = comparison.days().get(1);
        if (days.size() <= Math.max(a, b)) {
            return reply(composer.text("chat.reply.noData", locale, place.name()), parsed, place);
        }
        String labelA = composer.text(DAY_LABELS.get(a), locale);
        String labelB = composer.text(DAY_LABELS.get(b), locale);
        return answer(message,
                weatherReply.compareFacts(place.name(), comparison.metric(), List.of(labelA, labelB),
                        List.of(days.get(a), days.get(b))),
                weatherReply.compareDays(place.name(), comparison.metric(), labelA, days.get(a), labelB, days.get(b), locale),
                parsed, place, locale, null);
    }

    /** So nhiệt độ / mưa / gió dự báo của hai nơi trong một ngày (hoặc từng ngày của tuần). Chỉ nêu chênh lệch số. */
    private AssistantBuildResult handlePlaceComparison(List<IntentFallbackParser.CompareMetric> metrics,
                                                       ProvinceGazetteer.Place a,
                                                       ProvinceGazetteer.Place b,
                                                       QueryUnderstanding.ParsedQuery parsed,
                                                       String message,
                                                       String bearerToken,
                                                       String locale) {
        List<Map<String, Object>> daysA = composer.list(
                platformClient.getDailyForecast(a.code(), DEFAULT_FORECAST_DAYS, bearerToken).get("items"));
        List<Map<String, Object>> daysB = composer.list(
                platformClient.getDailyForecast(b.code(), DEFAULT_FORECAST_DAYS, bearerToken).get("items"));
        IntentFallbackParser.TimeScope scope = parsed.timeScope();
        if (scope == IntentFallbackParser.TimeScope.MULTI_DAY) {
            List<Map<String, Object>> shownA = weatherReply.daysAsked(message, daysA);
            List<Map<String, Object>> shownB = weatherReply.daysAsked(message, daysB);
            if (shownA.isEmpty() || shownB.isEmpty()) {
                return reply(composer.text("chat.reply.noData", locale, (shownA.isEmpty() ? a : b).name()), parsed, a);
            }
            return answer(message, weatherReply.comparePlacesFacts(a.name(), shownA, b.name(), shownB, metrics),
                    weatherReply.comparePlacesDays(a.name(), shownA, b.name(), shownB, metrics, locale),
                    parsed, a, locale, null);
        }
        int offset = scope == IntentFallbackParser.TimeScope.TOMORROW ? 1
                : scope == IntentFallbackParser.TimeScope.DAY_AFTER_TOMORROW ? 2 : 0;
        if (daysA.size() <= offset || daysB.size() <= offset) {
            return reply(composer.text("chat.reply.noData", locale, (daysA.size() <= offset ? a : b).name()), parsed, a);
        }
        Map<String, Object> dayA = daysA.get(offset);
        Map<String, Object> dayB = daysB.get(offset);
        return answer(message,
                weatherReply.comparePlacesFacts(a.name(), List.of(dayA), b.name(), List.of(dayB), metrics),
                weatherReply.comparePlaces(a.name(), dayA, b.name(), dayB, composer.text(DAY_LABELS.get(offset), locale),
                        metrics, locale),
                parsed, a, locale, null);
    }

    private AssistantBuildResult handleCompareYesterday(QueryUnderstanding.ParsedQuery parsed,
                                                        ProvinceGazetteer.Place place,
                                                        String message,
                                                        String bearerToken,
                                                        String locale) {
        Map<String, Object> data = platformClient.getCompareYesterday(place.code(), bearerToken);
        if (!Boolean.TRUE.equals(data.get("available"))) {
            return reply(composer.text("chat.reply.compare.none", locale, place.name()), parsed, place);
        }
        return answer(message, factSheets.compareYesterday(place.name(), data),
                factSheets.compareYesterdayText(place.name(), data), parsed, place, locale, null);
    }

    private AssistantBuildResult handleAirQuality(QueryUnderstanding.ParsedQuery parsed,
                                                  ProvinceGazetteer.Place place,
                                                  String message,
                                                  String bearerToken,
                                                  String locale) {
        Map<String, Object> data = composer.map(platformClient.getAirQuality(place.provinceCode(), bearerToken));
        String fallback = composer.airQuality(place.name(), data, locale);
        if (composer.map(data.get("current")).get("aqi") == null) {
            return reply(fallback, parsed, place);
        }
        return answer(message, factSheets.air(place.name(), data), fallback, parsed, place, locale, null);
    }

    private AssistantBuildResult handleHazard(QueryUnderstanding.ParsedQuery parsed,
                                              ProvinceGazetteer.Place place,
                                              String message,
                                              String bearerToken,
                                              String locale) {
        Map<String, Object> data = platformData.hazards(parsed.intent(), bearerToken);
        if (data.isEmpty()) {
            return reply(composer.text("chat.reply.unavailable", locale), parsed, place);
        }
        String province = place == null ? null : place.provinceCode();
        String name = place == null ? null : place.name();
        String text = switch (parsed.intent()) {
            case IntentTypes.STORMS -> composer.storms(data, locale);
            case IntentTypes.FLOODS -> composer.floods(data, province, name, locale);
            default -> composer.advisories(data, province, name, locale);
        };
        Map<String, Object> facts = switch (parsed.intent()) {
            case IntentTypes.STORMS -> factSheets.storms(data);
            case IntentTypes.FLOODS -> factSheets.floods(data, province, name);
            default -> factSheets.advisories(data, province, name);
        };
        return answer(message, facts, text, parsed, place, locale, null);
    }

    private AssistantBuildResult handleSimulationProposal(JwtUserPrincipal user,
                                                          QueryUnderstanding.ParsedQuery parsed,
                                                          ProvinceGazetteer.Place place,
                                                          String message,
                                                          String bearerToken,
                                                          String locale) {
        // "Gió tăng 2 km/h" trong khi gió chỉnh theo %: hỏi lại, không tự hiểu con số theo đơn vị khác.
        Optional<String> foreignUnit = parser.foreignUnit(message);
        if (foreignUnit.isPresent()) {
            String key = foreignUnit.get();
            AssistantBuildResult rejected = reply(composer.text("chat.reply.sim.unit", locale,
                    composer.text("chat.sim.param." + key, locale), composer.text("chat.sim.unit." + key, locale),
                    composer.text("chat.sim.unitExample." + key, locale)), parsed, place);
            rejected.metadata().put(REJECTED_UNIT, key);
            return rejected;
        }
        SimulationProposer.Proposal proposal = proposer.propose(user, place, parsed.adjustments(), parsed.hours(),
                parsed.sustained(), bearerToken, locale);
        if (proposal.needsPlace()) {
            return askPlace(parsed, locale);
        }
        if (proposal.action() == null) {
            AssistantBuildResult rejected = reply(proposal.message(), parsed, place);
            if (proposal.rejectedHours() != null) {
                rejected.metadata().put(REJECTED_HOURS, proposal.rejectedHours());
            }
            return rejected;
        }
        return new AssistantBuildResult(proposal.message(),
                Map.of("regionCode", proposal.action().getRegionCode(), "understoodBy", parsed.understoodBy()),
                proposal.action());
    }

    private AssistantBuildResult handleSimulationExplain(QueryUnderstanding.ParsedQuery parsed,
                                                         ProvinceGazetteer.Place place,
                                                         String message,
                                                         String bearerToken,
                                                         String locale) {
        String sessionId = parsed.sessionId();
        Map<String, Object> session;
        if (sessionId != null) {
            session = platformClient.getSession(sessionId, bearerToken);
        } else {
            session = platformData.latestCompletedSession(bearerToken);
            sessionId = stringOr(session.get("id"), null);
        }
        if (sessionId == null || session.isEmpty()) {
            return reply(composer.text("chat.reply.sim.noSession", locale), parsed, null);
        }

        Map<String, Object> regionSeries = platformData.regionSeries(session, sessionId,
                place == null ? null : place.provinceCode(), bearerToken);
        if (regionSeries == null) {
            return askPlace(parsed, locale);
        }
        AssistantBuildResult result = answer(message, factSheets.simulation(session, regionSeries),
                parser.buildSimulationExplanation(session, regionSeries, locale), parsed, place, locale,
                ExplainTexts.HINT);
        result.metadata().put("sessionId", sessionId);
        result.metadata().put("regionCode", regionSeries.get("regionCode"));
        return result;
    }

    private record AssistantBuildResult(String content,
                                        Map<String, Object> metadata,
                                        PendingSimulationAction pendingAction) {
    }
}
