package com.weather.service1.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StylePatcherTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final StylePatcher patcher = new StylePatcher(mapper, new AppProperties());

    @Test
    void patchesLegacyAndExpressionFilters() throws Exception {
        JsonNode style = mapper.readTree("""
                {"version":8,"sources":{},"layers":[
                  {"id":"boundary_disputed","type":"line","source-layer":"boundary"},
                  {"id":"admin_sub","type":"line","source-layer":"boundary"},
                  {"id":"water","type":"fill","source-layer":"water","filter":["==","class","ocean"]},
                  {"id":"label_legacy","type":"symbol","source-layer":"place","filter":["all",["==","class","city"],["!has","capital"]],
                   "layout":{"text-field":"{name:latin}\\n{name:nonlatin}"}},
                  {"id":"label_expr","type":"symbol","source-layer":"place","filter":["==",["get","class"],"town"],
                   "layout":{"text-field":["case",["has","name:nonlatin"],["get","name:nonlatin"],["get","name"]]}},
                  {"id":"shield","type":"symbol","source-layer":"transportation_name",
                   "layout":{"text-field":["to-string",["get","ref"]]}}
                ]}""");
        JsonNode within = new SpecialZones(mapper).withinGeometry();
        JsonNode out = patcher.patch(style, within, "light");

        assertThat(out.path("layers").size()).isEqualTo(4);
        assertThat(out.path("layers").findValuesAsText("id")).doesNotContain("boundary_disputed", "admin_sub");
        JsonNode legacy = out.path("layers").get(1);
        assertThat(legacy.path("filter").toString()).startsWith(
                "[\"all\",[\"all\",[\"==\",[\"get\",\"class\"],\"city\"],[\"!\",[\"has\",\"capital\"]]],[\"!\",[\"within\"");
        assertThat(legacy.path("layout").path("text-field").toString())
                .isEqualTo("[\"match\",[\"coalesce\",[\"get\",\"name\"],\"\"],[\"长沙市\",\"长沙\"],\"Trường Sa (Hồ Nam)\","
                        + "[\"coalesce\",[\"get\",\"name:vi\"],[\"get\",\"name:latin\"],[\"get\",\"name:en\"],[\"get\",\"name\"]]]");
        JsonNode expr = out.path("layers").get(2);
        assertThat(expr.path("filter").get(1).toString()).isEqualTo("[\"==\",[\"get\",\"class\"],\"town\"]");
        JsonNode shield = out.path("layers").get(3);
        assertThat(shield.path("layout").path("text-field").toString()).isEqualTo("[\"to-string\",[\"get\",\"ref\"]]");
        assertThat(shield.path("filter").get(0).asText()).isEqualTo("!");
        // Lớp không phải symbol giữ nguyên filter.
        assertThat(out.path("layers").get(0).path("filter").toString()).isEqualTo("[\"==\",\"class\",\"ocean\"]");
    }

    @Test
    void dropsDuplicateSeaLabelQuartersAndGuardsNumbers() throws Exception {
        JsonNode style = mapper.readTree("""
                {"version":8,"sources":{},"layers":[
                  {"id":"water_name_point_label","type":"symbol","source-layer":"water_name",
                   "filter":["match",["geometry-type"],["MultiPoint","Point"],true,false],"layout":{"text-field":"{name}"}},
                  {"id":"label_other","type":"symbol","source-layer":"place",
                   "filter":["match",["get","class"],["city","country"],false,true],"layout":{"text-field":"{name}"}},
                  {"id":"label_country_3","type":"symbol","source-layer":"place",
                   "filter":["all",["==",["get","class"],"country"],[">=",["get","rank"],3]],"layout":{"text-field":"{name}"}},
                  {"id":"shield","type":"symbol","source-layer":"transportation_name",
                   "filter":["<=","ref_length",6],"layout":{"text-field":"{ref}"}}
                ]}""");
        JsonNode out = patcher.patch(style, new SpecialZones(mapper).withinGeometry(), "light");
        String water = out.path("layers").get(0).path("filter").toString();
        assertThat(water).contains("[\"==\",[\"get\",\"name:vi\"],\"Biển Đông\"]")
                .contains("[\"==\",[\"get\",\"name:en\"],\"South China Sea\"]");
        assertThat(out.path("layers").get(1).path("filter").toString()).contains("[\"quarter\",\"neighbourhood\"]");
        assertThat(out.path("layers").get(2).path("filter").toString())
                .contains("[\">=\",[\"coalesce\",[\"get\",\"rank\"],-1.0E9],3]");
        assertThat(out.path("layers").get(3).path("filter").toString())
                .contains("[\"<=\",[\"coalesce\",[\"get\",\"ref_length\"],1.0E9],6]");
    }

    @Test
    void labelsPreferVietnameseThenLatinAndHideDuplicatePlaces() throws Exception {
        JsonNode style = mapper.readTree("""
                {"version":8,"sources":{},"layers":[
                  {"id":"place_town","type":"symbol","source-layer":"place","filter":["==",["get","class"],"town"],
                   "layout":{"text-field":["coalesce",["get","name_en"],["get","name"]]}},
                  {"id":"water_name_point_label","type":"symbol","source-layer":"water_name","layout":{"text-field":"{name}"}},
                  {"id":"poi","type":"symbol","source-layer":"poi","layout":{"text-field":"{name}"}}
                ]}""");
        JsonNode out = patcher.patch(style, new SpecialZones(mapper).withinGeometry(), "dark");

        // Tên: name:vi -> name:latin (tên Latin gốc / tiếng Anh / phiên âm) -> name:en -> name: nhãn nước láng giềng
        // không còn rơi về chữ Lào / Thái / Khmer của "name"; Trường Sa (Hồ Nam) vẫn được đổi tên.
        JsonNode textField = out.path("layers").get(0).path("layout").path("text-field");
        assertThat(textField.get(3).asText()).isEqualTo("Trường Sa (Hồ Nam)");
        assertThat(textField.get(4).toString()).isEqualTo(
                "[\"coalesce\",[\"get\",\"name:vi\"],[\"get\",\"name:latin\"],[\"get\",\"name:en\"],[\"get\",\"name\"]]");

        // Nhãn "Đặc khu Cát Hải" thứ hai (nút OSM 369488431 -> id OpenMapTiles 3694884311) bị ẩn khỏi lớp place;
        // bộ lọc chủ quyền (within Hoàng Sa / Trường Sa) vẫn giữ; lớp khác không bị lọc theo id.
        String town = out.path("layers").get(0).path("filter").toString();
        assertThat(town).contains("[\"match\",[\"id\"],[3694884311],false,true]")
                .contains("[\"!\",[\"within\",{\"type\":\"MultiPolygon\"");
        assertThat(out.path("layers").get(2).path("filter").toString()).doesNotContain("3694884311")
                .contains("[\"!\",[\"within\"");

        // Nhãn biển: bỏ nhãn Biển Đông / South China Sea / West Philippine Sea và tên chỉ có chữ bản địa (vd. tên Hán
        // của núi ngầm ở Biển Đông).
        String water = out.path("layers").get(1).path("filter").toString();
        assertThat(water).contains("[\"==\",[\"get\",\"name:vi\"],\"Biển Đông\"]")
                .contains("[\"==\",[\"get\",\"name:latin\"],\"South China Sea\"]")
                .contains("[\"==\",[\"get\",\"name:en\"],\"West Philippine Sea\"]")
                .contains("[\"any\",[\"has\",\"name:vi\"],[\"has\",\"name:latin\"],[\"has\",\"name:en\"]]")
                .contains("[\"!\",[\"within\"");
    }

    @Test
    void suppressedPlaceIdsAreConfigurable() throws Exception {
        AppProperties props = new AppProperties();
        props.getMap().getBasemap().setSuppressedPlaceIds(List.of());
        JsonNode style = mapper.readTree("""
                {"version":8,"sources":{},"layers":[
                  {"id":"label_town","type":"symbol","source-layer":"place","layout":{"text-field":"{name}"}}]}""");
        JsonNode out = new StylePatcher(mapper, props).patch(style, new SpecialZones(mapper).withinGeometry(), "light");
        assertThat(out.path("layers").get(0).path("filter").toString())
                .doesNotContain("[\"id\"]")
                .contains("[\"quarter\",\"neighbourhood\"]")
                .contains("[\"!\",[\"within\"");
    }
}
