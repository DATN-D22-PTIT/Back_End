package com.weather.service2.component;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Chọn trạng thái thời tiết đại diện trong ngày: trạng thái xuất hiện nhiều nhất trong các mốc giờ 06:00-18:00;
 * nếu hòa, chọn trạng thái nghiêm trọng hơn (mưa &gt; mây &gt; nắng). Quy tắc tách riêng để unit test.
 */
@Component
@RequiredArgsConstructor
public class DailyConditionReducer {

    private final ConditionCatalog conditions;

    /** Trả mã WMO đại diện; null nếu danh sách rỗng. */
    public Integer representative(List<Integer> weatherCodes) {
        if (weatherCodes == null || weatherCodes.isEmpty()) {
            return null;
        }
        Map<Integer, Integer> counts = new HashMap<>();
        for (Integer code : weatherCodes) {
            counts.merge(code, 1, Integer::sum);
        }
        Integer best = null;
        int bestCount = -1;
        int bestSeverity = -1;
        for (Map.Entry<Integer, Integer> e : counts.entrySet()) {
            int severity = conditions.severity(e.getKey());
            if (e.getValue() > bestCount || (e.getValue() == bestCount && severity > bestSeverity)) {
                best = e.getKey();
                bestCount = e.getValue();
                bestSeverity = severity;
            }
        }
        return best;
    }
}
