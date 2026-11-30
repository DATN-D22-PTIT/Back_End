package com.weather.chatbot.component;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dựng bảng số liệu (khóa tiếng Việt) cho LLM từ dữ liệu thật của service1 / simulation-service: chất lượng không khí,
 * bão, lũ, cảnh báo và kết quả mô phỏng. Chênh lệch mô phỏng - dự báo gốc do code tính, không để LLM tính.
 */
@Component
@RequiredArgsConstructor
public class FactSheetBuilder {

    private static final int MAX_ITEMS = 8;
    private static final Map<String, String> PARAM_LABELS = Map.of(
            "temperature", "nhiệt độ (°C)", "humidity", "độ ẩm (điểm %)", "precipitation", "lượng mưa (% so với gốc)",
            "windSpeed", "tốc độ gió (% so với gốc)", "pressure", "áp suất (hPa)", "cloudCover", "mây (điểm %)");

    private final ReplyComposer composer;

    public Map<String, Object> air(String place, Map<String, Object> data) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("nơi", place);
        Map<String, Object> current = new LinkedHashMap<>();
        copy(composer.map(data.get("current")), current, "aqi", "AQI", "levelLabel", "mức", "dominantPollutant",
                "chất ô nhiễm chính", "pm25", "PM2.5 µg/m³", "pm10", "PM10 µg/m³", "o3", "O3 µg/m³", "no2", "NO2 µg/m³",
                "so2", "SO2 µg/m³", "uvIndex", "UV");
        facts.put("chất lượng không khí hiện tại", current);
        return facts;
    }

    public Map<String, Object> storms(Map<String, Object> data) {
        List<Map<String, Object>> active = new ArrayList<>();
        for (Map<String, Object> s : composer.list(data.get("storms"))) {
            if (Boolean.TRUE.equals(s.get("active"))) {
                Map<String, Object> item = new LinkedHashMap<>();
                copy(s, item, "name", "tên", "category", "loại", "alertLevel", "mức cảnh báo GDACS", "maxWindKmh",
                        "gió mạnh nhất km/h", "nearestDistanceKm", "khoảng cách gần nhất tới Việt Nam km");
                item.put("ảnh hưởng đến Việt Nam", Boolean.TRUE.equals(s.get("affectsVietnam")) ? "có" : "chưa");
                active.add(item);
            }
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("số bão / áp thấp đang hoạt động", active.size());
        facts.put("danh sách", active.stream().limit(MAX_ITEMS).toList());
        return facts;
    }

    /** provinceCode null = cả nước. */
    public Map<String, Object> floods(Map<String, Object> data, String provinceCode, String placeName) {
        List<Map<String, Object>> stations = composer.list(data.get("stations")).stream()
                .filter(s -> provinceCode == null || provinceCode.equals(s.get("provinceCode"))).toList();
        List<Map<String, Object>> high = new ArrayList<>();
        long unknown = 0;
        for (Map<String, Object> s : stations) {
            if (s.get("level") == null) {
                unknown++;
            }
            Map<String, Object> peak = composer.map(s.get("peak"));
            if (isHigh(s.get("level")) || isHigh(peak.get("level"))) {
                Map<String, Object> item = new LinkedHashMap<>();
                copy(s, item, "name", "trạm", "river", "sông", "level", "mức hiện tại");
                put(item, "lưu lượng hôm nay m³/s", composer.map(s.get("today")).get("discharge"));
                put(item, "đỉnh dự báo ngày", peak.get("date"));
                put(item, "mức ở đỉnh", peak.get("level"));
                high.add(item);
            }
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("phạm vi", placeName == null ? "cả nước" : placeName);
        facts.put("số trạm theo dõi lũ", stations.size());
        facts.put("số trạm chưa có ngưỡng lũ nên chưa đánh giá được", unknown);
        facts.put("số trạm đang hoặc sắp cao", high.size());
        facts.put("danh sách trạm cao", high.stream().limit(MAX_ITEMS).toList());
        return facts;
    }

    public Map<String, Object> advisories(Map<String, Object> data, String provinceCode, String placeName) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> a : composer.list(data.get("items"))) {
            if (provinceCode == null || provinceCode.equals(a.get("regionCode"))) {
                Map<String, Object> item = new LinkedHashMap<>();
                copy(a, item, "title", "cảnh báo", "regionName", "nơi", "level", "mức", "from", "từ", "to", "đến");
                items.add(item);
            }
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("phạm vi", placeName == null ? "cả nước" : placeName);
        facts.put("số cảnh báo đang hiệu lực", items.size());
        facts.put("danh sách", items.stream().limit(MAX_ITEMS).toList());
        return facts;
    }

    /** Kết quả một phiên mô phỏng của một khu vực: thông số người dùng đặt + chênh lệch theo mốc giờ. */
    public Map<String, Object> simulation(Map<String, Object> session, Map<String, Object> series) {
        List<Map<String, Object>> hours = composer.list(series.get("hours"));
        Map<String, Object> facts = new LinkedHashMap<>();
        put(facts, "kịch bản", session.get("scenarioName"));
        put(facts, "khu vực", series.get("regionName"));
        Map<String, Object> changes = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : composer.map(session.get("adjustedParams")).entrySet()) {
            if (e.getValue() instanceof Number n && n.doubleValue() != 0) {
                changes.put(PARAM_LABELS.getOrDefault(e.getKey(), e.getKey()), n);
            }
        }
        facts.put("thay đổi người dùng đặt", changes);
        facts.put("số giờ mô phỏng", hours.size());

        List<Map<String, Object>> points = new ArrayList<>();
        double bestAbs = -1;
        int bestHour = 0;
        double bestDelta = 0;
        for (int i = 0; i < hours.size(); i++) {
            Double delta = delta(hours.get(i), "temp");
            if (delta != null && Math.abs(delta) > bestAbs) {
                bestAbs = Math.abs(delta);
                bestHour = i + 1;
                bestDelta = delta;
            }
        }
        for (int idx : new int[]{0, 5, 11, 23, hours.size() - 1}) {
            if (idx >= 0 && idx < hours.size() && points.stream().noneMatch(p -> p.get("sau mấy giờ").equals(idx + 1))) {
                Map<String, Object> h = hours.get(idx);
                Map<String, Object> point = new LinkedHashMap<>();
                point.put("sau mấy giờ", idx + 1);
                values(point, h, "nhiệt độ", "temp", "°C");
                values(point, h, "độ ẩm", "humidity", "%");
                values(point, h, "lượng mưa", "precipitation", "mm/h");
                values(point, h, "tốc độ gió", "windSpeed", "m/s");
                points.add(point);
            }
        }
        facts.put("so sánh mô phỏng với dự báo gốc tại các mốc", points);
        if (bestAbs >= 0) {
            Map<String, Object> peak = new LinkedHashMap<>();
            peak.put("sau mấy giờ", bestHour);
            peak.put("chênh nhiệt độ °C", round(bestDelta, 2));
            facts.put("mốc nhiệt độ chênh nhiều nhất", peak);
        }
        return facts;
    }

    private void values(Map<String, Object> point, Map<String, Object> hour, String label, String key, String unit) {
        Map<String, Object> base = composer.map(hour.get("baseline"));
        Map<String, Object> pred = composer.map(hour.get("predicted"));
        if (base.get(key) instanceof Number b && pred.get(key) instanceof Number p) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("dự báo gốc " + unit, round(b.doubleValue(), 2));
            v.put("mô phỏng " + unit, round(p.doubleValue(), 2));
            v.put("chênh " + unit, round(p.doubleValue() - b.doubleValue(), 2));
            point.put(label, v);
        }
    }

    private Double delta(Map<String, Object> hour, String key) {
        Map<String, Object> base = composer.map(hour.get("baseline"));
        Map<String, Object> pred = composer.map(hour.get("predicted"));
        return base.get(key) instanceof Number b && pred.get(key) instanceof Number p
                ? p.doubleValue() - b.doubleValue() : null;
    }

    private boolean isHigh(Object level) {
        return level != null && !"NORMAL".equals(level);
    }

    /** pairs = khóa nguồn, nhãn, khóa nguồn, nhãn... Bỏ giá trị rỗng. */
    private void copy(Map<String, Object> from, Map<String, Object> to, String... pairs) {
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            put(to, pairs[i + 1], from.get(pairs[i]));
        }
    }

    private void put(Map<String, Object> map, String key, Object value) {
        if (value != null && !(value instanceof String s && s.isBlank())) {
            map.put(key, value instanceof Double d ? (Object) round(d, 2) : value);
        }
    }

    private double round(double value, int digits) {
        double scale = Math.pow(10, digits);
        return Math.round(value * scale) / scale;
    }
}
