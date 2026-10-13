package com.weather.service1.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weather.service1.config.AppProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Vá style OpenFreeMap (MapLibre style spec):
 * <ul>
 *   <li>mọi text-field có dùng tên -> tiếng Việt, rồi chữ Latin, rồi tên gốc:
 *       ["coalesce", ["get","name:vi"], ["get","name:latin"], ["get","name:en"], ["get","name"]] (giữ biển số đường "ref").
 *       name:latin của OpenMapTiles bằng chính "name" khi tên viết chữ Latin (tên tiếng Việt không có name:vi vẫn giữ nguyên),
 *       còn tên chữ Lào / Thái / Khmer / Hán thì là tên tiếng Anh hoặc phiên âm Latin;</li>
 *   <li>bỏ boundary_disputed và mọi lớp ranh giới hành chính (source-layer "boundary"): hệ thống tự vẽ ranh giới;</li>
 *   <li>thêm ["!", ["within", HS_TS]] vào filter của mọi lớp symbol: không nhãn basemap nào hiện trong vùng Hoàng Sa / Trường Sa;</li>
 *   <li>bỏ nhãn biển "Biển Đông" / "South China Sea" / "West Philippine Sea" của basemap (hệ thống tự vẽ nhãn "Biển Đông"),
 *       nhãn biển / eo biển / địa hình đáy biển chỉ có tên chữ bản địa (vd. tên Hán của các núi ngầm ở Biển Đông) và nhãn
 *       khu phố (place=quarter/neighbourhood) gây rối;</li>
 *   <li>ẩn nhãn địa danh trùng lặp của OSM theo id (app.map.basemap.suppressed-place-ids, vd. nhãn "Đặc khu Cát Hải" thứ hai);</li>
 *   <li>thành phố Trường Sa của Trung Quốc (长沙, Hồ Nam) hiển thị "Trường Sa (Hồ Nam)" để không nhầm với quần đảo Trường Sa;</li>
 *   <li>so sánh số trên thuộc tính có thể thiếu (rank, ref_length...) được bọc coalesce để MapLibre không cảnh báo null.</li>
 * </ul>
 * sources / glyphs / sprite giữ nguyên (tiles.openfreemap.org).
 */
@Component
public class StylePatcher {

    /** Phiên bản cách vá: tăng khi đổi logic để style đã vá trong cache (Hazelcast) không còn được dùng. */
    public static final int VERSION = 2;

    private static final Set<String> LEGACY_COMPARISON = Set.of("==", "!=", "<", "<=", ">", ">=");
    private static final Set<String> ORDER_COMPARISON = Set.of("<", "<=", ">", ">=");
    /** Tên gốc (chữ Hán) của TP. Trường Sa, Hồ Nam trong OSM. */
    private static final List<String> CHANGSHA = List.of("长沙市", "长沙");
    private static final String CHANGSHA_LABEL = "Trường Sa (Hồ Nam)";
    /** Thứ tự ưu tiên thuộc tính tên của nhãn: tiếng Việt, chữ Latin (tên Latin gốc / tiếng Anh / phiên âm), tiếng Anh, tên gốc. */
    private static final List<String> NAME_KEYS = List.of("name:vi", "name:latin", "name:en", "name");

    private final ObjectMapper mapper;
    private final List<Long> suppressedPlaceIds;

    public StylePatcher(ObjectMapper mapper, AppProperties props) {
        this.mapper = mapper;
        this.suppressedPlaceIds = List.copyOf(props.getMap().getBasemap().getSuppressedPlaceIds());
    }

    public ObjectNode patch(JsonNode upstream, JsonNode withinGeometry, String theme) {
        ObjectNode style = upstream.deepCopy();
        style.put("name", "WeatherTwin " + theme);
        ArrayNode layers = mapper.createArrayNode();
        for (JsonNode layerNode : style.path("layers")) {
            if (!(layerNode instanceof ObjectNode layer) || isBoundaryLayer(layer)) {
                continue;
            }
            JsonNode layout = layer.get("layout");
            if (layout instanceof ObjectNode layoutObj && layoutObj.has("text-field") && usesName(layoutObj.get("text-field"))) {
                layoutObj.set("text-field", nameExpression());
            }
            if ("symbol".equals(layer.path("type").asText())) {
                List<JsonNode> extra = new ArrayList<>();
                ArrayNode notWithin = mapper.createArrayNode().add("!");
                notWithin.add(mapper.createArrayNode().add("within").add(withinGeometry.deepCopy()));
                extra.add(notWithin);
                String sourceLayer = layer.path("source-layer").asText("");
                if ("water_name".equals(sourceLayer)) {
                    extra.add(notSouthChinaSea());
                    extra.add(hasReadableName());
                }
                if ("place".equals(sourceLayer)) {
                    extra.add(notClass("quarter", "neighbourhood"));
                    if (!suppressedPlaceIds.isEmpty()) {
                        extra.add(notIds(suppressedPlaceIds));
                    }
                }
                JsonNode filter = layer.get("filter");
                ArrayNode all = mapper.createArrayNode().add("all");
                if (filter != null && !filter.isNull()) {
                    all.add(guardNumbers(toExpression(filter)));
                }
                extra.forEach(all::add);
                layer.set("filter", all.size() == 2 ? all.get(1) : all);
            }
            layers.add(layer);
        }
        style.set("layers", layers);
        return style;
    }

    static boolean isBoundaryLayer(JsonNode layer) {
        String id = layer.path("id").asText("");
        return id.equals("boundary_disputed") || id.startsWith("boundary") || id.startsWith("admin")
                || "boundary".equals(layer.path("source-layer").asText());
    }

    /** text-field có đọc thuộc tính tên (name, name:latin, name_en...) không; biểu thức chỉ dùng "ref" thì giữ. */
    private static boolean usesName(JsonNode textField) {
        if (textField.isTextual()) {
            return textField.asText().contains("{name");
        }
        String s = textField.toString();
        return s.contains("\"name") || s.contains("{name");
    }

    private ArrayNode nameExpression() {
        ArrayNode coalesce = mapper.createArrayNode().add("coalesce");
        NAME_KEYS.forEach(k -> coalesce.add(mapper.createArrayNode().add("get").add(k)));
        ArrayNode names = mapper.createArrayNode();
        CHANGSHA.forEach(names::add);
        return mapper.createArrayNode().add("match")
                .add(mapper.createArrayNode().add("coalesce").add(mapper.createArrayNode().add("get").add("name")).add(""))
                .add(names).add(CHANGSHA_LABEL).add(coalesce);
    }

    /**
     * Loại nhãn Biển Đông của basemap (trùng với nhãn "Biển Đông" hệ thống tự vẽ), kể cả tên nước ngoài đặt cho một phần
     * Biển Đông ("West Philippine Sea").
     */
    private ArrayNode notSouthChinaSea() {
        ArrayNode any = mapper.createArrayNode().add("any");
        any.add(eq("name:vi", "Biển Đông"));
        any.add(eq("name:en", "South China Sea"));
        any.add(eq("name_en", "South China Sea"));
        any.add(eq("name:latin", "South China Sea"));
        any.add(eq("name", "南海"));
        any.add(eq("name:en", "West Philippine Sea"));
        any.add(eq("name:latin", "West Philippine Sea"));
        return mapper.createArrayNode().add("!").add(any);
    }

    /**
     * Nhãn biển / eo biển / địa hình đáy biển phải có tên tiếng Việt hoặc chữ Latin: bỏ tên chỉ có chữ bản địa (vd. tên Hán
     * do Trung Quốc đặt cho núi ngầm, sống ngầm ở Biển Đông ngoài vùng Hoàng Sa / Trường Sa).
     */
    private ArrayNode hasReadableName() {
        ArrayNode any = mapper.createArrayNode().add("any");
        NAME_KEYS.stream().filter(k -> !"name".equals(k)).forEach(k -> any.add(mapper.createArrayNode().add("has").add(k)));
        return any;
    }

    /** ["match", ["id"], [ids], false, true]: ẩn feature có id trong danh sách. */
    private ArrayNode notIds(List<Long> ids) {
        ArrayNode values = mapper.createArrayNode();
        ids.forEach(values::add);
        return mapper.createArrayNode().add("match").add(mapper.createArrayNode().add("id")).add(values).add(false).add(true);
    }

    private ArrayNode notClass(String... classes) {
        ArrayNode values = mapper.createArrayNode();
        for (String c : classes) {
            values.add(c);
        }
        ArrayNode match = mapper.createArrayNode().add("match")
                .add(mapper.createArrayNode().add("coalesce").add(mapper.createArrayNode().add("get").add("class")).add(""))
                .add(values).add(true).add(false);
        return mapper.createArrayNode().add("!").add(match);
    }

    private ArrayNode eq(String key, String value) {
        return mapper.createArrayNode().add("==")
                .add(mapper.createArrayNode().add("get").add(key)).add(value);
    }

    /**
     * [op, ["get", k], số] với op thứ tự (&lt;, &lt;=, &gt;, &gt;=): thuộc tính thiếu -> coalesce về giá trị làm điều kiện sai,
     * tránh cảnh báo "Expected value to be of type number, but found null" của MapLibre.
     */
    JsonNode guardNumbers(JsonNode expr) {
        if (!expr.isArray() || expr.isEmpty()) {
            return expr;
        }
        ArrayNode out = mapper.createArrayNode();
        for (JsonNode child : expr) {
            out.add(child.isArray() ? guardNumbers(child) : child);
        }
        String op = out.get(0).isTextual() ? out.get(0).asText() : "";
        if (ORDER_COMPARISON.contains(op) && out.size() == 3) {
            JsonNode a = out.get(1);
            JsonNode b = out.get(2);
            if (isGet(a) && b.isNumber()) {
                // get op số: thiếu -> vô cùng về phía làm điều kiện sai.
                double missing = op.startsWith("<") ? 1e9 : -1e9;
                out.set(1, mapper.createArrayNode().add("coalesce").add(a).add(missing));
            } else if (a.isNumber() && isGet(b)) {
                double missing = op.startsWith("<") ? -1e9 : 1e9;
                out.set(2, mapper.createArrayNode().add("coalesce").add(b).add(missing));
            }
        }
        return out;
    }

    private static boolean isGet(JsonNode n) {
        return n.isArray() && n.size() == 2 && "get".equals(n.get(0).asText()) && n.get(1).isTextual();
    }

    /** Đổi filter kiểu cũ (legacy) sang biểu thức để kết hợp được với "within" trong cùng "all". */
    JsonNode toExpression(JsonNode filter) {
        if (!filter.isArray() || filter.isEmpty() || !filter.get(0).isTextual()) {
            return filter;
        }
        String op = filter.get(0).asText();
        switch (op) {
            case "all", "any", "none" -> {
                boolean legacy = false;
                for (int i = 1; i < filter.size(); i++) {
                    legacy |= isLegacy(filter.get(i));
                }
                if (!legacy) {
                    return filter;
                }
                ArrayNode out = mapper.createArrayNode().add("none".equals(op) ? "any" : op);
                for (int i = 1; i < filter.size(); i++) {
                    out.add(toExpression(filter.get(i)));
                }
                return "none".equals(op) ? mapper.createArrayNode().add("!").add(out) : out;
            }
            default -> {
                return isLegacy(filter) ? convertLegacy(filter) : filter;
            }
        }
    }

    private boolean isLegacy(JsonNode f) {
        if (!f.isArray() || f.isEmpty() || !f.get(0).isTextual()) {
            return false;
        }
        String op = f.get(0).asText();
        if (op.equals("all") || op.equals("any") || op.equals("none")) {
            for (int i = 1; i < f.size(); i++) {
                if (isLegacy(f.get(i))) {
                    return true;
                }
            }
            return false;
        }
        if (op.equals("!has")) {
            return true;
        }
        if (LEGACY_COMPARISON.contains(op)) {
            return f.size() == 3 && f.get(1).isTextual();
        }
        if (op.equals("in") || op.equals("!in")) {
            return f.size() >= 2 && f.get(1).isTextual() && (f.size() != 3 || !f.get(2).isArray());
        }
        return false;
    }

    private JsonNode convertLegacy(JsonNode f) {
        String op = f.get(0).asText();
        if (op.equals("!has")) {
            return mapper.createArrayNode().add("!").add(mapper.createArrayNode().add("has").add(f.get(1).asText()));
        }
        JsonNode getter = getter(f.get(1).asText());
        if (LEGACY_COMPARISON.contains(op)) {
            return mapper.createArrayNode().add(op).add(getter).add(f.get(2));
        }
        ArrayNode values = mapper.createArrayNode();
        for (int i = 2; i < f.size(); i++) {
            values.add(f.get(i));
        }
        boolean in = op.equals("in");
        if (values.isEmpty()) {
            return mapper.getNodeFactory().booleanNode(!in);
        }
        return mapper.createArrayNode().add("match").add(getter).add(values).add(in).add(!in);
    }

    private JsonNode getter(String key) {
        return switch (key) {
            case "$type" -> mapper.createArrayNode().add("geometry-type");
            case "$id" -> mapper.createArrayNode().add("id");
            default -> mapper.createArrayNode().add("get").add(key);
        };
    }
}
