package com.weather.chatbot.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.weather.chatbot.client.WeatherPlatformClient;
import com.weather.chatbot.constant.AgentTools;
import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.constant.SimulationModes;
import com.weather.chatbot.model.PendingSimulationAction;
import com.weather.security.jwt.JwtUserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Thực thi các công cụ do LLM chọn (xem {@link AgentTools}) bằng token của chính người dùng, nên phân quyền của từng service
 * vẫn nguyên. Kết quả là bảng số liệu thật (hoặc thông báo lỗi để LLM nói lại với người dùng); LLM không tự tạo số liệu.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentToolExecutor {

    private static final int FORECAST_HOURS = 48;
    private static final int FORECAST_DAYS = 7;

    /** content: bảng số liệu hoặc {"lỗi": ...}; action: thẻ mô phỏng chờ xác nhận (nếu có); intent: để lưu vào lịch sử. */
    public record Outcome(Map<String, Object> content, PendingSimulationAction action, String intent) {
    }

    private final PlaceResolver placeResolver;
    private final WeatherPlatformClient platformClient;
    private final WeatherReplyBuilder weatherReply;
    private final FactSheetBuilder factSheets;
    private final ReplyComposer composer;
    private final SimulationProposer proposer;
    private final PlatformData platformData;

    public Outcome execute(String tool, JsonNode args, JwtUserPrincipal user, String bearerToken, String locale) {
        try {
            return switch (tool) {
                case AgentTools.GET_WEATHER -> weather(args, bearerToken);
                case AgentTools.COMPARE_YESTERDAY -> compareYesterday(args, bearerToken);
                case AgentTools.GET_AIR_QUALITY -> airQuality(args, bearerToken);
                case AgentTools.GET_HAZARDS -> hazards(args, bearerToken);
                case AgentTools.PROPOSE_SIMULATION -> proposeSimulation(args, user, bearerToken, locale);
                case AgentTools.EXPLAIN_SIMULATION -> explainSimulation(args, user, bearerToken);
                default -> error(IntentTypes.GENERAL_HELP, "Không có công cụ tên " + tool);
            };
        } catch (Exception ex) {
            log.warn("Công cụ {} lỗi: {}", tool, ex.getMessage());
            return error(IntentTypes.GENERAL_HELP, "Công cụ đang lỗi, hãy xin người dùng thử lại sau.");
        }
    }

    private Outcome weather(JsonNode args, String bearer) {
        Optional<ProvinceGazetteer.Place> found = placeResolver.resolve(text(args, "place"), bearer);
        if (found.isEmpty()) {
            return placeNotFound(IntentTypes.WEATHER_FORECAST_HOURLY, text(args, "place"));
        }
        ProvinceGazetteer.Place place = found.get();
        String when = text(args, "when");
        List<Map<String, Object>> days = composer.list(
                platformClient.getDailyForecast(place.code(), FORECAST_DAYS, bearer).get("items"));
        boolean week = "week".equals(when);
        List<Map<String, Object>> hours = week ? List.of() : composer.list(
                platformClient.getHourlyForecast(place.code(), FORECAST_HOURS, bearer).get("items"));
        int offset = switch (when) {
            case "tomorrow" -> 1;
            case "day_after_tomorrow" -> 2;
            default -> 0;
        };
        boolean today = offset == 0 && !week;
        if (today ? hours.isEmpty() : days.isEmpty() || (!week && days.size() <= offset)) {
            return error(IntentTypes.WEATHER_FORECAST_HOURLY, "Chưa có dữ liệu dự báo cho " + place.name() + ".");
        }

        Map<String, Object> day = week || days.size() <= offset ? Map.of() : days.get(offset);
        List<Map<String, Object>> shown = week ? days : List.of(day);
        List<Map<String, Object>> warnings = platformData.warningsFor(place, shown, bearer);
        Map<String, Object> facts;
        if (week) {
            facts = weatherReply.weekFacts(place.name(), days, warnings);
        } else if (today) {
            Map<String, Object> now = hours.stream().filter(i -> Boolean.TRUE.equals(i.get("isCurrent"))).findFirst()
                    .orElse(hours.get(0));
            facts = weatherReply.todayFacts(place.name(), now, days.isEmpty() ? Map.of() : days.get(0), hours, warnings);
        } else {
            facts = weatherReply.dayFacts(place.name(), offset == 1 ? "ngày mai" : "ngày kia", day, hours, warnings);
        }
        return new Outcome(facts, null, week ? IntentTypes.WEATHER_FORECAST_DAILY : IntentTypes.WEATHER_FORECAST_HOURLY);
    }

    private Outcome compareYesterday(JsonNode args, String bearer) {
        Optional<ProvinceGazetteer.Place> found = placeResolver.resolve(text(args, "place"), bearer);
        if (found.isEmpty()) {
            return placeNotFound(IntentTypes.WEATHER_COMPARE_YESTERDAY, text(args, "place"));
        }
        Map<String, Object> data = platformClient.getCompareYesterday(found.get().code(), bearer);
        if (!Boolean.TRUE.equals(data.get("available"))) {
            return error(IntentTypes.WEATHER_COMPARE_YESTERDAY, "Chưa đủ số liệu hôm qua tại " + found.get().name() + ".");
        }
        return new Outcome(factSheets.compareYesterday(found.get().name(), data), null, IntentTypes.WEATHER_COMPARE_YESTERDAY);
    }

    private Outcome airQuality(JsonNode args, String bearer) {
        Optional<ProvinceGazetteer.Place> found = placeResolver.resolve(text(args, "place"), bearer);
        if (found.isEmpty()) {
            return placeNotFound(IntentTypes.AIR_QUALITY, text(args, "place"));
        }
        Map<String, Object> data = composer.map(platformClient.getAirQuality(found.get().provinceCode(), bearer));
        if (composer.map(data.get("current")).get("aqi") == null) {
            return error(IntentTypes.AIR_QUALITY, "Chưa có số liệu chất lượng không khí cho " + found.get().name() + ".");
        }
        return new Outcome(factSheets.air(found.get().name(), data), null, IntentTypes.AIR_QUALITY);
    }

    private Outcome hazards(JsonNode args, String bearer) {
        String kind = text(args, "kind");
        String intent = switch (kind) {
            case "storms" -> IntentTypes.STORMS;
            case "floods" -> IntentTypes.FLOODS;
            default -> IntentTypes.ADVISORIES;
        };
        ProvinceGazetteer.Place place = null;
        if (!text(args, "place").isBlank() && !"storms".equals(kind)) {
            Optional<ProvinceGazetteer.Place> found = placeResolver.resolve(text(args, "place"), bearer);
            if (found.isEmpty()) {
                return placeNotFound(intent, text(args, "place"));
            }
            place = found.get();
        }
        Map<String, Object> data = platformData.hazards(intent, bearer);
        if (data.isEmpty()) {
            return error(intent, "Chưa tải được dữ liệu lúc này.");
        }
        String province = place == null ? null : place.provinceCode();
        String name = place == null ? null : place.name();
        Map<String, Object> facts = switch (intent) {
            case IntentTypes.STORMS -> factSheets.storms(data);
            case IntentTypes.FLOODS -> factSheets.floods(data, province, name);
            default -> factSheets.advisories(data, province, name);
        };
        return new Outcome(facts, null, intent);
    }

    private Outcome proposeSimulation(JsonNode args, JwtUserPrincipal user, String bearer, String locale) {
        Optional<ProvinceGazetteer.Place> found = placeResolver.resolve(text(args, "place"), bearer);
        if (found.isEmpty()) {
            return placeNotFound(IntentTypes.SIMULATION_PROPOSE, text(args, "place"));
        }
        Map<String, Double> adjustments = new LinkedHashMap<>();
        for (String key : AgentTools.SIMULATION_PARAMS.keySet()) {
            JsonNode v = args.path(key);
            if (v.isNumber() && v.asDouble() != 0) {
                adjustments.put(key, v.asDouble());
            }
        }
        Integer hours = args.path("hours").isInt() ? args.path("hours").asInt() : null;
        SimulationProposer.Proposal proposal = proposer.propose(user, found.get(), adjustments, hours, bearer, locale);
        if (proposal.action() == null) {
            return error(IntentTypes.SIMULATION_PROPOSE, proposal.message() == null ? "Thiếu địa điểm." : proposal.message());
        }
        PendingSimulationAction a = proposal.action();
        boolean sustained = args.path("sustained").asBoolean(false);
        a.setMode(sustained ? SimulationModes.SUSTAINED : SimulationModes.SHOCK);
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("đã tạo thẻ xác nhận", true);
        content.put("khu vực", a.getRegionName());
        content.put("thời lượng giờ", a.getHorizonHours());
        content.put("thay đổi", a.getModifications());
        content.put("cách áp", sustained ? "duy trì suốt thời gian mô phỏng" : "áp một lần lúc bắt đầu");
        content.put("lưu ý", "Chưa chạy gì: người dùng phải bấm nút Xác nhận chạy trên thẻ. Hãy nói ngắn gọn như vậy.");
        return new Outcome(content, a, IntentTypes.SIMULATION_PROPOSE);
    }

    private Outcome explainSimulation(JsonNode args, JwtUserPrincipal user, String bearer) {
        if (!SimulationProposer.canRun(user)) {
            return error(IntentTypes.SIMULATION_EXPLAIN, "Chỉ tài khoản Nhà nghiên cứu hoặc Quản trị viên xem được mô phỏng.");
        }
        String sessionId = text(args, "session_id");
        Map<String, Object> session;
        if (!sessionId.isBlank()) {
            session = platformClient.getSession(sessionId, bearer);
        } else {
            session = platformData.latestCompletedSession(bearer);
            sessionId = session.get("id") instanceof String s ? s : "";
        }
        if (sessionId.isBlank() || session.isEmpty()) {
            return error(IntentTypes.SIMULATION_EXPLAIN, "Chưa có phiên mô phỏng nào hoàn thành.");
        }
        String asked = null;
        if (!text(args, "place").isBlank()) {
            asked = placeResolver.resolve(text(args, "place"), bearer).map(ProvinceGazetteer.Place::provinceCode).orElse(null);
        }
        Map<String, Object> series = platformData.regionSeries(session, sessionId, asked, bearer);
        if (series == null) {
            return error(IntentTypes.SIMULATION_EXPLAIN, "Cần biết khu vực nào. Hãy hỏi người dùng.");
        }
        return new Outcome(factSheets.simulation(session, series), null, IntentTypes.SIMULATION_EXPLAIN);
    }

    private Outcome placeNotFound(String intent, String text) {
        return error(intent, text.isBlank()
                ? "Chưa biết địa điểm. Hãy hỏi người dùng tỉnh / thành phố nào."
                : "Không tìm thấy địa điểm \"" + text + "\". Hãy nhờ người dùng cho tên tỉnh / thành phố.");
    }

    private Outcome error(String intent, String message) {
        return new Outcome(Map.of("lỗi", message), null, intent);
    }

    private String text(JsonNode args, String key) {
        return args.path(key).isTextual() ? args.path(key).asText().trim() : "";
    }
}
