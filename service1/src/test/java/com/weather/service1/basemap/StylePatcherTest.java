package com.weather.service1.basemap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.boundary.SpecialZones;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StylePatcherTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final StylePatcher patcher = new StylePatcher(mapper);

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
                        + "[\"coalesce\",[\"get\",\"name:vi\"],[\"get\",\"name\"]]]");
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
}
