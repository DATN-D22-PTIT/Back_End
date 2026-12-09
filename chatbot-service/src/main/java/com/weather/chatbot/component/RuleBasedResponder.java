package com.weather.chatbot.component;

import com.weather.chatbot.client.WeatherPlatformClient;
import com.weather.chatbot.constant.ExplainTexts;
import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.constant.SimulationModes;
import com.weather.chatbot.model.ChatConversation;
import com.weather.chatbot.model.ChatMessage;
import com.weather.chatbot.model.PendingSimulationAction;
import com.weather.security.jwt.JwtUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
    /** Khóa metadata: số giờ mô phỏng vừa bị từ chối (không nhớ cho lượt sau). */
    public static final String REJECTED_HOURS = "rejectedHours";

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

    /** Câu trả lời, metadata, thẻ mô phỏng chờ xác nhận (nếu có) và ý định đã hiểu. */
    public record Outcome(String content, Map<String, Object> metadata, PendingSimulationAction pendingAction, String intent) {
    }

    /**
     * Hiểu câu hỏi (agent cục bộ trên Ollama nếu có, không thì từ khóa + Ollama), trả lời và cập nhật ngữ cảnh hội thoại (địa
     * điểm, ý định, thông số) trong {@code conversation}. {@code history}: các tin nhắn trước câu này.
     */
    public Outcome respond(JwtUserPrincipal user, String bearerToken, ChatConversation conversation,
                           List<ChatMessage> history, String message, String locale) {
        Optional<LocalAgent.Reading> local = localAgent.read(history, message, locale);
        if (local.isPresent() && local.get().replyKey() != null) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("understoodBy", LocalAgent.UNDERSTOOD_BY);
            metadata.put("writtenBy", "TEMPLATE");
            return new Outcome(composer.text(local.get().replyKey(), locale), metadata, null, IntentTypes.GENERAL_HELP);
        }
        QueryUnderstanding.ParsedQuery parsed = local.map(LocalAgent.Reading::parsed)
                .orElseGet(() -> understanding.understand(message, contextOf(conversation)));
        ProvinceGazetteer.Place said = resolvePlace(parsed, bearerToken);
        AssistantBuildResult built = buildAssistantReply(user, bearerToken, parsed, said, conversation, message, locale);
        remember(conversation, parsed, said);
        return new Outcome(built.content(), built.metadata(), built.pendingAction(), parsed.intent());
    }

    private QueryUnderstanding.Context contextOf(ChatConversation c) {
        return new QueryUnderstanding.Context(c.getLastIntent(),
                c.getLastTimeScope() == null ? null : IntentFallbackParser.TimeScope.valueOf(c.getLastTimeScope()),
                c.getLastAdjustments(), c.getLastHours());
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
            case IntentTypes.WEATHER_COMPARE_YESTERDAY ->
                    place == null ? askPlace(parsed, locale) : handleCompareYesterday(parsed, place, message, bearerToken, locale);
            case IntentTypes.AIR_QUALITY ->
                    place == null ? askPlace(parsed, locale) : handleAirQuality(parsed, place, message, bearerToken, locale);
            case IntentTypes.ADVISORIES, IntentTypes.STORMS, IntentTypes.FLOODS ->
                    handleHazard(parsed, said, message, bearerToken, locale);
            case IntentTypes.SIMULATION_PROPOSE ->
                    handleSimulationProposal(user, parsed, place, bearerToken, locale);
            case IntentTypes.SIMULATION_EXPLAIN ->
                    handleSimulationExplain(parsed, said, message, bearerToken, locale);
            // Khái niệm thời tiết chưa có tiêu chuẩn ("có nồm không") vẫn là câu hỏi thời tiết: trả số liệu kèm câu nói rõ không kết luận.
            default -> unsupportedTerms.find(message).isPresent()
                    ? (place == null ? askPlace(parsed, locale) : handleWeather(parsed, place, message, bearerToken, locale))
                    : reply(composer.text(parser.isSmallTalk(message) ? "chat.reply.help" : "chat.reply.offTopic", locale),
                            parsed, null);
        };
    }

    private AssistantBuildResult askPlace(QueryUnderstanding.ParsedQuery parsed, String locale) {
        String text = parsed.placeText() == null
                ? composer.text("chat.reply.askPlace", locale)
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
        if (!written.byLlm()) {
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
        IntentFallbackParser.TimeScope scope = parsed.timeScope();
        boolean today = scope == null || scope == IntentFallbackParser.TimeScope.TODAY;
        boolean multiDay = scope == IntentFallbackParser.TimeScope.MULTI_DAY;
        List<Map<String, Object>> days = composer.list(
                platformClient.getDailyForecast(place.code(), DEFAULT_FORECAST_DAYS, bearerToken).get("items"));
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
        } else if (today) {
            Map<String, Object> now = hours.stream()
                    .filter(i -> Boolean.TRUE.equals(i.get("isCurrent"))).findFirst().orElse(hours.get(0));
            text = weatherReply.today(place.name(), now, day, hours, warnings, locale);
            facts = weatherReply.todayFacts(place.name(), now, day, hours, warnings);
        } else {
            text = weatherReply.day(place.name(), dayKey, day, hours, warnings, locale);
            facts = weatherReply.dayFacts(place.name(), composer.text(dayKey, "vi"), day, hours, warnings);
        }
        return answer(message, facts, text, parsed, place, locale, null);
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
                                                          String bearerToken,
                                                          String locale) {
        SimulationProposer.Proposal proposal = proposer.propose(user, place, parsed.adjustments(), parsed.hours(),
                bearerToken, locale);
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
        proposal.action().setMode(parsed.sustained() ? SimulationModes.SUSTAINED : SimulationModes.SHOCK);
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
