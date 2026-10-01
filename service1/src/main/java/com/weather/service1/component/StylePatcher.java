package com.weather.service1.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Vá style OpenFreeMap (MapLibre style spec):
 * <ul>
 *   <li>mọi text-field có dùng tên -> ["coalesce", ["get","name:vi"], ["get","name"]] (giữ biển số đường "ref");</li>
 *   <li>bỏ boundary_disputed và mọi lớp ranh giới hành chính (source-layer "boundary"): hệ thống tự vẽ ranh giới;</li>
 *   <li>thêm ["!", ["within", HS_TS]] vào filter của mọi lớp symbol: không nhãn basemap nào hiện trong vùng Hoàng Sa / Trường Sa;</li>
 *   <li>bỏ nhãn biển "Biển Đông" / "South China Sea" của basemap (hệ thống tự vẽ nhãn "Biển Đông") và nhãn khu phố
 *       (place=quarter/neighbourhood) gây rối;</li>
 *   <li>thành phố Trường Sa của Trung Quốc (长沙, Hồ Nam) hiển thị "Trường Sa (Hồ Nam)" để không nhầm với quần đảo Trường Sa;</li>
 *   <li>so sánh số trên thuộc tính có thể thiếu (rank, ref_length...) được bọc coalesce để MapLibre không cảnh báo null.</li>
 * </ul>
 * sources / glyphs / sprite giữ nguyên (tiles.openfreemap.org).
 */
@Component
public class StylePatcher {

    private static final Set<String> LEGACY_COMPARISON = Set.of("==", "!=", "<", "<=", ">", ">=");
    private static final Set<String> ORDER_COMPARISON = Set.of("<", "<=", ">", ">=");
    /** Tên gốc (chữ Hán) của TP. Trường Sa, Hồ Nam trong OSM. */
    private static final List<String> CHANGSHA = List.of("长沙市", "长沙");
    private static final String CHANGSHA_LABEL = "Trường Sa (Hồ Nam)";

    private final ObjectMapper mapper;

    public StylePatcher(ObjectMapper mapper) {
        this.mapper = mapper;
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
                }
                if ("place".equals(sourceLayer)) {
                    extra.add(notClass("quarter", "neighbourhood"));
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
        coalesce.add(mapper.createArrayNode().add("get").add("name:vi"));
        coalesce.add(mapper.createArrayNode().add("get").add("name"));
        ArrayNode names = mapper.createArrayNode();
        CHANGSHA.forEach(names::add);
        return mapper.createArrayNode().add("match")
                .add(mapper.createArrayNode().add("coalesce").add(mapper.createArrayNode().add("get").add("name")).add(""))
                .add(names).add(CHANGSHA_LABEL).add(coalesce);
    }

    /** Loại nhãn biển Đông của basemap (trùng với nhãn "Biển Đông" hệ thống tự vẽ). */
    private ArrayNode notSouthChinaSea() {
        ArrayNode any = mapper.createArrayNode().add("any");
        any.add(eq("name:vi", "Biển Đông"));
        any.add(eq("name:en", "South China Sea"));
        any.add(eq("name_en", "South China Sea"));
        any.add(eq("name", "南海"));
        return mapper.createArrayNode().add("!").add(any);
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
