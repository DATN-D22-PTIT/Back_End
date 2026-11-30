package com.weather.chatbot.service.impl;

import com.weather.chatbot.client.OllamaClient;
import com.weather.chatbot.client.WeatherPlatformClient;
import com.weather.chatbot.component.AnswerWriter;
import com.weather.chatbot.component.FactSheetBuilder;
import com.weather.chatbot.component.IntentFallbackParser;
import com.weather.chatbot.component.ProvinceGazetteer;
import com.weather.chatbot.component.QueryUnderstanding;
import com.weather.chatbot.component.ReplyComposer;
import com.weather.chatbot.component.WeatherReplyBuilder;
import com.weather.chatbot.config.AppProperties;
import com.weather.chatbot.constant.ChatRoles;
import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.constant.MessageKeys;
import com.weather.chatbot.dto.request.CreateConversationRequest;
import com.weather.chatbot.dto.request.SendMessageRequest;
import com.weather.chatbot.dto.response.ChatMessageResponse;
import com.weather.chatbot.dto.response.ChatReplyResponse;
import com.weather.chatbot.dto.response.ConversationResponse;
import com.weather.chatbot.mapper.ChatMapper;
import com.weather.chatbot.model.ChatConversation;
import com.weather.chatbot.model.ChatMessage;
import com.weather.chatbot.model.PendingSimulationAction;
import com.weather.chatbot.repository.ChatConversationRepository;
import com.weather.chatbot.repository.ChatMessageRepository;
import com.weather.chatbot.service.ChatService;
import com.weather.chatbot.util.TextUtils;
import com.weather.commons.exception.AppException;
import com.weather.security.jwt.JwtUserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Triển khai {@link ChatService}. Mọi số liệu đều lấy trực tiếp từ service1 / service2 / simulation-service;
 * LLM (Ollama) chỉ dùng để hỗ trợ diễn đạt tự nhiên trên số liệu đã chốt.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {

    private static final String ACTION_RUN_SIMULATION = "RUN_SIMULATION";
    private static final int DEFAULT_SIMULATION_HOURS = 24;
    private static final int DEFAULT_FORECAST_HOURS = 48;
    private static final int DEFAULT_FORECAST_DAYS = 7;
    private static final String REJECTED_HOURS = "rejectedHours";
    private static final String EXPLAIN_QUESTION = "Hãy cho tôi biết kết quả mô phỏng vừa chạy.";
    private static final String EXPLAIN_HINT = "Đây là kết quả mô phỏng what-if, không phải dự báo. Tóm tắt người dùng đã "
            + "thay đổi gì, kết quả chênh so với dự báo gốc ra sao và thay đổi theo thời gian thế nào, nêu mốc chênh lớn "
            + "nhất. Không giải thích cơ chế vật lý ngoài bảng. Có thể dùng 4-6 câu.";

    private final ChatConversationRepository conversationRepository;
    private final ChatMessageRepository messageRepository;
    private final ChatMapper mapper;
    private final OllamaClient ollamaClient;
    private final WeatherPlatformClient platformClient;
    private final IntentFallbackParser parser;
    private final QueryUnderstanding understanding;
    private final ReplyComposer composer;
    private final WeatherReplyBuilder weatherReply;
    private final AnswerWriter answerWriter;
    private final FactSheetBuilder factSheets;
    private final ProvinceGazetteer gazetteer;
    private final AppProperties props;

    @Override
    public List<ConversationResponse> listConversations(String userId) {
        return conversationRepository.findByUserIdOrderByUpdatedAtDesc(userId).stream()
                .map(mapper::toConversationResponse)
                .toList();
    }

    @Override
    public ConversationResponse createConversation(String userId, CreateConversationRequest request) {
        Instant now = Instant.now();
        String title = (request != null && request.getTitle() != null && !request.getTitle().isBlank())
                ? request.getTitle().trim()
                : "Trò chuyện mới";
        ChatConversation saved = conversationRepository.save(ChatConversation.builder()
                .userId(userId)
                .title(title)
                .createdAt(now)
                .updatedAt(now)
                .build());
        return mapper.toConversationResponse(saved);
    }

    @Override
    public List<ChatMessageResponse> getMessages(String userId, String conversationId) {
        requireOwnedConversation(userId, conversationId);
        return messageRepository.findByConversationIdOrderByCreatedAtAsc(conversationId).stream()
                .map(mapper::toMessageResponse)
                .toList();
    }

    @Override
    public void deleteConversation(String userId, String conversationId) {
        ChatConversation conversation = requireOwnedConversation(userId, conversationId);
        messageRepository.deleteByConversationId(conversation.getId());
        conversationRepository.delete(conversation);
    }

    @Override
    public ChatReplyResponse sendMessage(JwtUserPrincipal user,
                                         String bearerToken,
                                         String conversationId,
                                         SendMessageRequest request) {
        ChatConversation conversation = requireOwnedConversation(user.userId(), conversationId);
        Instant userTs = Instant.now();
        String rawMessage = request.getMessage().trim();
        String locale = (request.getLocale() == null || request.getLocale().isBlank()) ? "vi" : request.getLocale();

        ChatMessage userMessage = messageRepository.save(ChatMessage.builder()
                .conversationId(conversationId)
                .role(ChatRoles.USER)
                .content(rawMessage)
                .createdAt(userTs)
                .build());

        QueryUnderstanding.ParsedQuery parsed = understanding.understand(rawMessage, contextOf(conversation));
        ProvinceGazetteer.Place said = resolvePlace(parsed, bearerToken);
        AssistantBuildResult built = buildAssistantReply(user, bearerToken, parsed, said, conversation, rawMessage, locale);
        remember(conversation, parsed, said);
        // Thời lượng vừa bị từ chối, hoặc kịch bản đã được đề xuất xong, thì không nhớ cho lượt sau
        // (chỉ kế thừa thông số khi chatbot vừa hỏi lại thông số còn thiếu).
        if (built.metadata().containsKey(REJECTED_HOURS) || built.pendingAction() != null) {
            conversation.setLastHours(null);
            conversation.setLastAdjustments(null);
        }

        ChatMessage assistantMessage = messageRepository.save(ChatMessage.builder()
                .conversationId(conversationId)
                .role(ChatRoles.ASSISTANT)
                .content(built.content())
                .intent(parsed.intent())
                .metadata(built.metadata())
                .pendingAction(built.pendingAction())
                .createdAt(Instant.now())
                .build());

        if ("Trò chuyện mới".equals(conversation.getTitle()) || "New conversation".equals(conversation.getTitle())) {
            conversation.setTitle(rawMessage.length() > 60 ? rawMessage.substring(0, 60) + "..." : rawMessage);
        }
        conversation.setUpdatedAt(Instant.now());
        conversation = conversationRepository.save(conversation);

        return ChatReplyResponse.builder()
                .conversation(mapper.toConversationResponse(conversation))
                .userMessage(mapper.toMessageResponse(userMessage))
                .assistantMessage(mapper.toMessageResponse(assistantMessage))
                .build();
    }

    @Override
    public ChatMessageResponse confirmAction(JwtUserPrincipal user,
                                             String bearerToken,
                                             String conversationId,
                                             String messageId) {
        ChatConversation conversation = requireOwnedConversation(user.userId(), conversationId);
        ChatMessage message = messageRepository.findByIdAndConversationId(messageId, conversationId)
                .orElseThrow(() -> AppException.notFound(MessageKeys.MESSAGE_NOT_FOUND));

        PendingSimulationAction action = message.getPendingAction();
        if (action == null || !ChatRoles.ACTION_PENDING.equals(action.getStatus())) {
            throw AppException.badRequest(MessageKeys.ACTION_NOT_PENDING);
        }
        if (!canRunSimulation(user)) {
            throw AppException.unauthorized(MessageKeys.ACTION_FORBIDDEN);
        }

        try {
            Instant start = Instant.now().truncatedTo(ChronoUnit.HOURS);
            Map<String, Object> area = new LinkedHashMap<>();
            area.put("type", action.getTargetType());
            if ("ZONE".equals(action.getTargetType())) {
                area.put("zoneCode", action.getRegionCode());
            } else {
                area.put("regionCode", action.getRegionCode());
            }

            Map<String, Object> scenarioPayload = new LinkedHashMap<>();
            scenarioPayload.put("name", action.getScenarioName());
            scenarioPayload.put("description", "Tạo từ Trợ lý AI WeatherTwin");
            scenarioPayload.put("area", area);
            scenarioPayload.put("period", Map.of(
                    "start", start.toString(),
                    "hours", action.getHorizonHours()
            ));
            scenarioPayload.put("adjustedParams", action.getModifications());

            Map<String, Object> scenario = platformClient.createScenario(scenarioPayload, bearerToken);
            String scenarioId = stringVal(scenario.get("id"), null);
            if (scenarioId == null) {
                throw new IllegalStateException("Không nhận được ID kịch bản từ simulation-service");
            }
            action.setScenarioId(scenarioId);

            Map<String, Object> runSession = platformClient.runScenario(
                    scenarioId, "Chạy qua xác nhận Trợ lý AI", bearerToken);
            String sessionId = stringVal(runSession.get("id"), null);
            if (sessionId == null) {
                throw new IllegalStateException("Không nhận được ID phiên mô phỏng từ simulation-service");
            }
            action.setSessionId(sessionId);

            Map<String, Object> finalSession = waitForSession(sessionId, bearerToken);
            String status = stringVal(finalSession.get("status"), "RUNNING");

            if ("FAILED".equalsIgnoreCase(status)) {
                action.setStatus(ChatRoles.ACTION_FAILED);
                action.setErrorMessage(stringVal(finalSession.get("errorMessage"), "Phiên mô phỏng thất bại"));
                action.setResolvedAt(Instant.now());
                message.setContent("Phiên mô phỏng thất bại: " + action.getErrorMessage());
            } else {
                action.setStatus(ChatRoles.ACTION_CONFIRMED);
                action.setResolvedAt(Instant.now());
                if ("COMPLETED".equalsIgnoreCase(status)) {
                    Map<String, Object> series = platformClient.getSessionRegionResults(
                            sessionId, action.getRegionCode(), bearerToken);
                    AnswerWriter.Written written = answerWriter.write(EXPLAIN_QUESTION,
                            factSheets.simulation(finalSession, series),
                            parser.buildSimulationExplanation(finalSession, series, "vi"), "vi", EXPLAIN_HINT);
                    message.setContent("Đã chạy xong mô phỏng (phiên " + sessionId + ").\n\n" + written.text());
                } else {
                    message.setContent("Đã khởi chạy mô phỏng thành công (phiên " + sessionId
                            + ", trạng thái hiện tại: " + status + "). Bạn có thể xem trực tiếp ở trang Mô phỏng.");
                }
            }
        } catch (Exception ex) {
            log.warn("Lỗi khi thực thi mô phỏng từ xác nhận chatbot: {}", ex.getMessage());
            action.setStatus(ChatRoles.ACTION_FAILED);
            action.setErrorMessage(ex.getMessage());
            action.setResolvedAt(Instant.now());
            message.setContent("Không thể chạy mô phỏng: " + ex.getMessage());
        }

        message.setPendingAction(action);
        ChatMessage saved = messageRepository.save(message);
        conversation.setUpdatedAt(Instant.now());
        conversationRepository.save(conversation);
        return mapper.toMessageResponse(saved);
    }

    @Override
    public ChatMessageResponse cancelAction(JwtUserPrincipal user,
                                            String bearerToken,
                                            String conversationId,
                                            String messageId) {
        ChatConversation conversation = requireOwnedConversation(user.userId(), conversationId);
        ChatMessage message = messageRepository.findByIdAndConversationId(messageId, conversationId)
                .orElseThrow(() -> AppException.notFound(MessageKeys.MESSAGE_NOT_FOUND));

        PendingSimulationAction action = message.getPendingAction();
        if (action == null || !ChatRoles.ACTION_PENDING.equals(action.getStatus())) {
            throw AppException.badRequest(MessageKeys.ACTION_NOT_PENDING);
        }

        action.setStatus(ChatRoles.ACTION_CANCELLED);
        action.setResolvedAt(Instant.now());
        message.setPendingAction(action);
        message.setContent("Đã hủy yêu cầu chạy mô phỏng \"" + action.getScenarioName() + "\".");

        ChatMessage saved = messageRepository.save(message);
        conversation.setUpdatedAt(Instant.now());
        conversationRepository.save(conversation);
        return mapper.toMessageResponse(saved);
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
        // Chỉ nhận kết quả trùng đúng tên (không đoán địa điểm gần giống); tỉnh được ưu tiên.
        String wanted = TextUtils.words(parsed.placeText());
        return platformClient.searchLocations(parsed.placeText(), bearerToken).stream()
                .filter(f -> TextUtils.words(stringVal(f.get("name"), ""))
                        .replaceFirst("^(tinh|thanh pho|phuong|xa|dac khu) ", "").equals(wanted))
                .min((x, y) -> Boolean.compare(!"PROVINCE".equals(x.get("level")), !"PROVINCE".equals(y.get("level"))))
                .map(f -> {
                    String code = stringVal(f.get("locationId"), null);
                    String province = "PROVINCE".equals(f.get("level")) ? code : stringVal(f.get("parentId"), null);
                    return new ProvinceGazetteer.Place(code, province,
                            stringVal(f.get("fullName"), stringVal(f.get("name"), parsed.placeText())));
                })
                .filter(place -> place.code() != null)
                .orElse(null);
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
            case IntentTypes.AIR_QUALITY ->
                    place == null ? askPlace(parsed, locale) : handleAirQuality(parsed, place, message, bearerToken, locale);
            case IntentTypes.ADVISORIES, IntentTypes.STORMS, IntentTypes.FLOODS ->
                    handleHazard(parsed, said, message, bearerToken, locale);
            case IntentTypes.SIMULATION_PROPOSE ->
                    handleSimulationProposal(user, parsed, place, bearerToken, locale);
            case IntentTypes.SIMULATION_EXPLAIN ->
                    handleSimulationExplain(parsed, said, message, bearerToken, locale);
            default ->
                    reply(composer.text(parser.isSmallTalk(message) ? "chat.reply.help" : "chat.reply.offTopic", locale),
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
        AssistantBuildResult result = reply(written.text(), parsed, place);
        result.metadata().put("writtenBy", written.byLlm() ? "LLM" : "TEMPLATE");
        return result;
    }

    private AssistantBuildResult handleWeather(QueryUnderstanding.ParsedQuery parsed,
                                               ProvinceGazetteer.Place place,
                                               String message,
                                               String bearerToken,
                                               String locale) {
        IntentFallbackParser.TimeScope scope = parsed.timeScope();
        WeatherReplyBuilder.Topic topic = weatherReply.topicOf(message);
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
        List<Map<String, Object>> warnings = warningsFor(place, shown, bearerToken);
        String text;
        Map<String, Object> facts;
        String dayKey = offset == 1 ? "chat.reply.tomorrow" : "chat.reply.dayAfter";
        if (multiDay) {
            text = weatherReply.week(place.name(), topic, shown, warnings, locale);
            facts = weatherReply.weekFacts(place.name(), shown, warnings);
        } else if (today) {
            Map<String, Object> now = hours.stream()
                    .filter(i -> Boolean.TRUE.equals(i.get("isCurrent"))).findFirst().orElse(hours.get(0));
            text = weatherReply.today(place.name(), topic, now, day, hours, warnings, locale);
            facts = weatherReply.todayFacts(place.name(), now, day, hours, warnings);
        } else {
            text = weatherReply.day(place.name(), dayKey, topic, day, hours, warnings, locale);
            facts = weatherReply.dayFacts(place.name(), composer.text(dayKey, "vi"), day, hours, warnings);
        }
        return answer(message, facts, polishWithOllama(text, locale), parsed, place, locale, null);
    }

    /** Cảnh báo của tỉnh chứa địa điểm, hiệu lực trong khoảng các ngày đang trả lời. */
    private List<Map<String, Object>> warningsFor(ProvinceGazetteer.Place place, List<Map<String, Object>> days,
                                                  String bearerToken) {
        List<String> dates = days.stream().map(d -> stringVal(d.get("date"), "")).filter(d -> !d.isEmpty()).sorted().toList();
        return composer.list(composer.map(platformClient.getAdvisories(bearerToken)).get("items")).stream()
                .filter(w -> place.provinceCode() != null && place.provinceCode().equals(w.get("regionCode")))
                .filter(w -> {
                    String from = stringVal(w.get("from"), "");
                    String to = stringVal(w.get("to"), "");
                    return dates.isEmpty() || from.length() < 10 || to.length() < 10
                            || (from.substring(0, 10).compareTo(dates.get(dates.size() - 1)) <= 0
                            && to.substring(0, 10).compareTo(dates.get(0)) >= 0);
                })
                .toList();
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
        Map<String, Object> data = composer.map(switch (parsed.intent()) {
            case IntentTypes.STORMS -> platformClient.getStorms(bearerToken);
            case IntentTypes.FLOODS -> platformClient.getFloods(bearerToken);
            default -> platformClient.getAdvisories(bearerToken);
        });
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
        if (!canRunSimulation(user)) {
            return reply(composer.text("chat.reply.sim.forbidden", locale), parsed, null);
        }
        Map<String, Double> adjustments = parsed.adjustments();
        if (adjustments.isEmpty()) {
            return reply(composer.text("chat.reply.sim.askParams", locale), parsed, place);
        }
        if (place == null || place.provinceCode() == null) {
            return askPlace(parsed, locale);
        }
        for (Map<String, Object> param : platformClient.getSimulationParams(bearerToken)) {
            Double value = adjustments.get(String.valueOf(param.get("key")));
            if (value != null && param.get("min") instanceof Number min && param.get("max") instanceof Number max
                    && (value < min.doubleValue() || value > max.doubleValue())) {
                return reply(composer.text("chat.reply.sim.outOfRange", locale, param.get("key"), min, max,
                        param.get("unit")), parsed, place);
            }
        }
        int hours = parsed.hours() == null ? DEFAULT_SIMULATION_HOURS : parsed.hours();
        Object maxHours = platformClient.getSimulationLimits(bearerToken).get("maxHours");
        if (hours < 1 || (maxHours instanceof Number max && hours > max.intValue())) {
            AssistantBuildResult rejected = reply(composer.text("chat.reply.sim.tooLong", locale, maxHours), parsed, place);
            rejected.metadata().put(REJECTED_HOURS, hours);
            return rejected;
        }

        // Mô phỏng chạy theo tỉnh; địa điểm cấp xã dùng tỉnh chứa nó.
        String regionName = place.code().equals(place.provinceCode())
                ? place.name()
                : gazetteer.find(place.name()).filter(p -> p.code().equals(place.provinceCode()))
                        .map(ProvinceGazetteer.Place::name).orElse(place.name());
        PendingSimulationAction action = PendingSimulationAction.builder()
                .actionType(ACTION_RUN_SIMULATION)
                .status(ChatRoles.ACTION_PENDING)
                .scenarioName(composer.text("chat.reply.sim.scenarioName", locale, regionName, hours))
                .targetType("PROVINCE")
                .regionCode(place.provinceCode())
                .regionName(regionName)
                .horizonHours(hours)
                .modifications(new LinkedHashMap<>(adjustments))
                .build();
        String summary = composer.text("chat.reply.sim.summary", locale, regionName, place.provinceCode(), hours,
                adjustments);
        return new AssistantBuildResult(summary,
                Map.of("regionCode", place.provinceCode(), "understoodBy", parsed.understoodBy()), action);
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
            session = platformClient.listRecentSessions(5, bearerToken).stream()
                    .filter(s -> "COMPLETED".equalsIgnoreCase(stringVal(s.get("status"), "")))
                    .findFirst()
                    .orElse(Map.of());
            sessionId = stringVal(session.get("id"), null);
        }
        if (sessionId == null || session.isEmpty()) {
            return reply(composer.text("chat.reply.sim.noSession", locale), parsed, null);
        }

        List<?> codes = session.get("regionCodes") instanceof List<?> list ? list : List.of();
        String asked = place == null ? null : place.provinceCode();
        String regionCode = codes.isEmpty() || (asked != null && codes.contains(asked))
                ? asked : String.valueOf(codes.get(0));
        if (regionCode == null) {
            return askPlace(parsed, locale);
        }
        Map<String, Object> regionSeries = platformClient.getSessionRegionResults(sessionId, regionCode, bearerToken);
        AssistantBuildResult result = answer(message, factSheets.simulation(session, regionSeries),
                parser.buildSimulationExplanation(session, regionSeries, locale), parsed, place, locale,
                EXPLAIN_HINT);
        result.metadata().put("sessionId", sessionId);
        result.metadata().put("regionCode", regionCode);
        return result;
    }

    private String polishWithOllama(String factualText, String locale) {
        if (!props.getOllama().isEnablePolish()) {
            return factualText;
        }
        String systemPrompt = props.getOllama().getSystemPromptPolish();
        if (systemPrompt == null || systemPrompt.isBlank()) {
            systemPrompt = "vi".equalsIgnoreCase(locale)
                    ? "Bạn là trợ lý thời tiết WeatherTwin AI. Diễn đạt lại đoạn thông tin thời tiết sau bằng tiếng Việt tự nhiên, ngắn gọn trong 1-2 câu.\n"
                    + "QUY TẮC BẮT BUỘC:\n"
                    + "1. Đúng phạm vi thời gian: Nếu dữ liệu chỉ nói về hôm nay thì CHỈ nói về hôm nay, tuyệt đối KHÔNG tự ý suy diễn hay thêm thông tin về ngày mai hoặc các ngày tiếp theo.\n"
                    + "2. Nếu dữ liệu nói về ngày mai thì CHỈ nói về ngày mai.\n"
                    + "3. TUYỆT ĐỐI giữ nguyên mọi con số và đơn vị đo trong dữ liệu gốc, không thay đổi hay bịa thêm bất kỳ số liệu nào."
                    : "You are WeatherTwin AI assistant. Rephrase this weather data naturally and concisely in 1-2 sentences.\n"
                    + "MANDATORY RULES:\n"
                    + "1. Preserve time scope: If the data is about today, ONLY talk about today. Strictly DO NOT add tomorrow or future days.\n"
                    + "2. If the data is about tomorrow, ONLY talk about tomorrow.\n"
                    + "3. Strictly preserve every number and unit.";
        }
        return ollamaClient.generate(systemPrompt, factualText).orElse(factualText);
    }

    private Map<String, Object> waitForSession(String sessionId, String bearerToken) throws InterruptedException {
        long deadline = System.currentTimeMillis() + props.getChat().getSimulationPollTimeout().toMillis();
        long intervalMs = Math.max(500L, props.getChat().getSimulationPollInterval().toMillis());
        Map<String, Object> session = platformClient.getSession(sessionId, bearerToken);
        while (System.currentTimeMillis() < deadline) {
            String status = stringVal(session.get("status"), "");
            if ("COMPLETED".equalsIgnoreCase(status) || "FAILED".equalsIgnoreCase(status)) {
                return session;
            }
            Thread.sleep(intervalMs);
            session = platformClient.getSession(sessionId, bearerToken);
        }
        return session;
    }

    private ChatConversation requireOwnedConversation(String userId, String conversationId) {
        return conversationRepository.findByIdAndUserId(conversationId, userId)
                .orElseThrow(() -> AppException.notFound(MessageKeys.CONVERSATION_NOT_FOUND));
    }

    private boolean canRunSimulation(JwtUserPrincipal user) {
        if (user == null || user.roles() == null) {
            return false;
        }
        return user.roles().stream()
                .anyMatch(r -> "ADMIN".equalsIgnoreCase(r) || "RESEARCHER".equalsIgnoreCase(r));
    }

    private String stringVal(Object v, String fallback) {
        return v instanceof String s && !s.isBlank() ? s : fallback;
    }

    private record AssistantBuildResult(String content,
                                        Map<String, Object> metadata,
                                        PendingSimulationAction pendingAction) {
    }
}
