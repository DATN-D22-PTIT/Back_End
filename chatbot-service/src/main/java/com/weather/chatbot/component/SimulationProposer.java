package com.weather.chatbot.component;

import com.weather.chatbot.client.WeatherPlatformClient;
import com.weather.chatbot.constant.ChatRoles;
import com.weather.chatbot.constant.SimulationModes;
import com.weather.chatbot.model.PendingSimulationAction;
import com.weather.security.jwt.JwtUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.weather.chatbot.util.ValueUtils.stringOr;

/**
 * Kiểm tra một kịch bản mô phỏng đề xuất (quyền, thông số, khoảng giá trị, giới hạn giờ theo simulation-service) rồi dựng
 * thẻ chờ xác nhận. Dùng chung cho luồng agent và luồng dự phòng; không chạy gì, người dùng còn phải bấm xác nhận.
 */
@Component
@RequiredArgsConstructor
public class SimulationProposer {

    public static final String ACTION_RUN_SIMULATION = "RUN_SIMULATION";
    /** Thời lượng khi người dùng không nói số giờ. */
    public static final int DEFAULT_HOURS = 24;

    private final WeatherPlatformClient platformClient;
    private final ProvinceGazetteer gazetteer;
    private final ReplyComposer composer;

    /**
     * Kết quả đề xuất. action != null: đã dựng thẻ, message là tóm tắt. Ngược lại message là lý do từ chối / câu hỏi lại;
     * needsPlace = thiếu địa điểm; rejectedHours != null = thời lượng bị từ chối (không nhớ cho lượt sau).
     */
    public record Proposal(String message, PendingSimulationAction action, boolean needsPlace, Integer rejectedHours) {
    }

    public static boolean canRun(JwtUserPrincipal user) {
        return user != null && user.roles() != null
                && user.roles().stream().anyMatch(r -> "ADMIN".equalsIgnoreCase(r) || "RESEARCHER".equalsIgnoreCase(r));
    }

    /** sustained: duy trì thay đổi suốt thời gian mô phỏng (SUSTAINED), ngược lại áp một lần lúc bắt đầu (SHOCK). */
    public Proposal propose(JwtUserPrincipal user, ProvinceGazetteer.Place place, Map<String, Double> adjustments,
                            Integer requestedHours, boolean sustained, String bearerToken, String locale) {
        if (!canRun(user)) {
            return new Proposal(composer.text("chat.reply.sim.forbidden", locale), null, false, null);
        }
        if (adjustments == null || adjustments.isEmpty()) {
            return new Proposal(composer.text("chat.reply.sim.askParams", locale), null, false, null);
        }
        if (place == null || place.provinceCode() == null) {
            return new Proposal(null, null, true, null);
        }
        Map<String, String> units = new LinkedHashMap<>();
        for (Map<String, Object> param : platformClient.getSimulationParams(bearerToken)) {
            String key = String.valueOf(param.get("key"));
            Double value = adjustments.get(key);
            if (value != null && param.get("min") instanceof Number min && param.get("max") instanceof Number max
                    && (value < min.doubleValue() || value > max.doubleValue())) {
                return new Proposal(composer.text("chat.reply.sim.outOfRange", locale, paramName(key, locale), min, max,
                        param.get("unit")), null, false, null);
            }
            units.put(key, stringOr(param.get("unit"), ""));
        }
        int hours = requestedHours == null ? DEFAULT_HOURS : requestedHours;
        Object maxHours = platformClient.getSimulationLimits(bearerToken).get("maxHours");
        if (hours < 1 || (maxHours instanceof Number max && hours > max.intValue())) {
            return new Proposal(composer.text("chat.reply.sim.tooLong", locale, maxHours), null, false, hours);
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
                .mode(sustained ? SimulationModes.SUSTAINED : SimulationModes.SHOCK)
                .build();
        List<String> changes = new ArrayList<>();
        adjustments.forEach((key, value) -> changes.add(
                (paramName(key, locale) + " " + signed(value) + " " + units.getOrDefault(key, "")).trim()));
        String summary = composer.text("chat.reply.sim.summary", locale, regionName, place.provinceCode(), hours,
                String.join(", ", changes), composer.text(sustained ? "chat.reply.sim.mode.sustained" : "chat.reply.sim.mode.shock",
                        locale));
        return new Proposal(summary, action, false, null);
    }

    private String paramName(String key, String locale) {
        return composer.text("chat.sim.param." + key, locale);
    }

    /** "+2", "-30", "+1.5": luôn có dấu, bỏ phần thập phân bằng 0. */
    private static String signed(double value) {
        return (value > 0 ? "+" : "") + BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
