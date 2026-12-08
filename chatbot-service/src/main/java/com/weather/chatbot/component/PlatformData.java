package com.weather.chatbot.component;

import com.weather.chatbot.client.WeatherPlatformClient;
import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.constant.SessionStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

import static com.weather.chatbot.util.ValueUtils.stringOr;

/** Lấy và lọc dữ liệu dùng chung của agent và luồng luật từ service1 / simulation-service. */
@Component
@RequiredArgsConstructor
public class PlatformData {

    private static final int RECENT_SESSIONS = 5;

    private final WeatherPlatformClient platformClient;
    private final ReplyComposer composer;

    /** Cảnh báo của tỉnh chứa địa điểm, hiệu lực trong khoảng các ngày đang trả lời. */
    public List<Map<String, Object>> warningsFor(ProvinceGazetteer.Place place, List<Map<String, Object>> days,
                                                 String bearerToken) {
        List<String> dates = days.stream().map(d -> stringOr(d.get("date"), "")).filter(d -> !d.isEmpty()).sorted().toList();
        return composer.list(composer.map(platformClient.getAdvisories(bearerToken)).get("items")).stream()
                .filter(w -> place.provinceCode() != null && place.provinceCode().equals(w.get("regionCode")))
                .filter(w -> {
                    String from = stringOr(w.get("from"), "");
                    String to = stringOr(w.get("to"), "");
                    return dates.isEmpty() || from.length() < 10 || to.length() < 10
                            || (from.substring(0, 10).compareTo(dates.get(dates.size() - 1)) <= 0
                            && to.substring(0, 10).compareTo(dates.get(0)) >= 0);
                })
                .toList();
    }

    /** Dữ liệu bão / lũ / cảnh báo theo ý định ({@link IntentTypes}); rỗng nếu không tải được. */
    public Map<String, Object> hazards(String intent, String bearerToken) {
        return composer.map(switch (intent) {
            case IntentTypes.STORMS -> platformClient.getStorms(bearerToken);
            case IntentTypes.FLOODS -> platformClient.getFloods(bearerToken);
            default -> platformClient.getAdvisories(bearerToken);
        });
    }

    /** Phiên mô phỏng hoàn thành gần nhất của người dùng; rỗng nếu chưa có. */
    public Map<String, Object> latestCompletedSession(String bearerToken) {
        return platformClient.listRecentSessions(RECENT_SESSIONS, bearerToken).stream()
                .filter(s -> SessionStatus.COMPLETED.equalsIgnoreCase(stringOr(s.get("status"), "")))
                .findFirst()
                .orElse(Map.of());
    }

    /** Vùng để đọc kết quả: vùng người dùng hỏi nếu phiên có, ngược lại vùng đầu tiên của phiên; null nếu không xác định. */
    public String regionCodeFor(Map<String, Object> session, String askedProvinceCode) {
        List<?> codes = session.get("regionCodes") instanceof List<?> list ? list : List.of();
        return codes.isEmpty() || (askedProvinceCode != null && codes.contains(askedProvinceCode))
                ? askedProvinceCode : String.valueOf(codes.get(0));
    }

    /**
     * Chuỗi kết quả theo giờ của một tỉnh trong phiên (GET /sessions/{id}/results/{regionCode}). Phiên chạy từ 8/12/2026 có
     * kết quả cho mọi tỉnh nên tỉnh người dùng hỏi được đọc trực tiếp (kể cả ngoài vùng kịch bản); phiên cũ chỉ có các tỉnh
     * của kịch bản -> không có thì lùi về {@link #regionCodeFor}. Thêm khóa "inScenario" (tỉnh có thuộc vùng kịch bản).
     * null khi không xác định được tỉnh.
     */
    public Map<String, Object> regionSeries(Map<String, Object> session, String sessionId, String askedProvinceCode,
                                            String bearerToken) {
        List<?> codes = session.get("regionCodes") instanceof List<?> list ? list : List.of();
        Map<String, Object> series = null;
        String code = askedProvinceCode;
        if (code != null) {
            series = platformClient.getSessionRegionResults(sessionId, code, bearerToken);
        }
        if (series == null || series.isEmpty()) {
            code = regionCodeFor(session, askedProvinceCode);
            if (code == null) {
                return null;
            }
            series = platformClient.getSessionRegionResults(sessionId, code, bearerToken);
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>(series == null ? Map.of() : series);
        out.putIfAbsent("regionCode", code);
        out.put("inScenario", codes.contains(code));
        return out;
    }
}
