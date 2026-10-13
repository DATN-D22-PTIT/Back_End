package com.weather.service1;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MapApiTest extends AbstractIntegrationTest {

    @Autowired
    ObjectMapper mapper;

    @Test
    void mapConfigContract() throws Exception {
        mvc.perform(get("/api/v1/map/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.basemap.provider").value("openfreemap"))
                .andExpect(jsonPath("$.data.basemap.styleUrl").value("/api/v1/map/style.json"))
                .andExpect(jsonPath("$.data.basemap.darkStyleUrl").value("/api/v1/map/style.json?theme=dark"))
                .andExpect(jsonPath("$.data.basemap.nativeMaxZoom").value(14))
                .andExpect(jsonPath("$.data.view.center[0]").value(16.2))
                .andExpect(jsonPath("$.data.view.center[1]").value(106.3))
                .andExpect(jsonPath("$.data.view.zoom").value(5.5))
                .andExpect(jsonPath("$.data.view.maxBounds[1][1]").value(122.0))
                .andExpect(jsonPath("$.data.communeMinZoom").value(9))
                .andExpect(jsonPath("$.data.layers.length()").value(12))
                .andExpect(jsonPath("$.data.layers[0].key").value("temp"))
                .andExpect(jsonPath("$.data.layers[8].key").value("dewPoint"))
                .andExpect(jsonPath("$.data.layers[8].unit").value("°C"))
                .andExpect(jsonPath("$.data.layers[10].key").value("thunder"))
                .andExpect(jsonPath("$.data.layers[10].metricField").value("cape"))
                .andExpect(jsonPath("$.data.layers[0].metricField").value("temp"))
                .andExpect(jsonPath("$.data.layers[0].stops[0][1]").value("#3b82f6"))
                .andExpect(jsonPath("$.data.radar.metadataUrl").value("https://api.rainviewer.com/public/weather-maps.json"))
                .andExpect(jsonPath("$.data.radar.colorScheme").value(2))
                .andExpect(jsonPath("$.data.radar.maxNativeZoom").value(7))
                .andExpect(jsonPath("$.data.sovereigntyLabels[0].text").value("Quần đảo Hoàng Sa (TP. Đà Nẵng)"))
                .andExpect(jsonPath("$.data.sovereigntyLabels[0].kind").value("ARCHIPELAGO"))
                .andExpect(jsonPath("$.data.sovereigntyLabels[1].text").value("Quần đảo Trường Sa (tỉnh Khánh Hòa)"))
                .andExpect(jsonPath("$.data.sovereigntyLabels[2].text").value("Biển Đông"))
                .andExpect(jsonPath("$.data.sovereigntyLabels[2].kind").value("SEA"))
                .andExpect(jsonPath("$.data.attributions.length()").value(org.hamcrest.Matchers.greaterThan(3)));
    }

    @Test
    void mapConfigLabelsFollowAcceptLanguage() throws Exception {
        mvc.perform(get("/api/v1/map/config").header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.layers[0].label").value("Temperature"))
                .andExpect(jsonPath("$.data.layers[3].label").value("Rain"))
                .andExpect(jsonPath("$.data.layers[5].label").value("Pressure"))
                .andExpect(jsonPath("$.data.layers[11].label").value("Feels like"))
                .andExpect(jsonPath("$.data.attributions[?(@.html =~ /Storms: .*GDACS.*/)]").exists())
                .andExpect(jsonPath("$.data.sovereigntyLabels[0].text").value("Hoàng Sa Archipelago (Đà Nẵng City)"))
                .andExpect(jsonPath("$.data.sovereigntyLabels[1].text").value("Trường Sa Archipelago (Khánh Hòa Province)"))
                .andExpect(jsonPath("$.data.sovereigntyLabels[2].text").value("East Sea"))
                .andExpect(jsonPath("$.data.basemap.attribution").value(org.hamcrest.Matchers.containsString("Data ©")))
                .andExpect(jsonPath("$.data.attributions[1].html").value(org.hamcrest.Matchers.startsWith("Weather: ")));
        mvc.perform(get("/api/v1/map/config"))
                .andExpect(jsonPath("$.data.layers[0].label").value("Nhiệt độ"))
                .andExpect(jsonPath("$.data.layers[6].label").value("Tầm nhìn"))
                .andExpect(jsonPath("$.data.basemap.attribution").value(org.hamcrest.Matchers.containsString("Dữ liệu ©")))
                .andExpect(jsonPath("$.data.attributions[2].html").value(org.hamcrest.Matchers.startsWith("Radar: <a href")));
        mvc.perform(get("/api/v1/map/style.json").param("theme", "blue").header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("map.theme.invalid"))
                .andExpect(jsonPath("$.message").value("theme must be light or dark"));
    }

    @Test
    void lightStyleIsPatched() throws Exception {
        MockHttpServletResponse res = mvc.perform(get("/api/v1/map/style.json"))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(res.getHeader("Cache-Control")).contains("max-age=3600").contains("public");
        JsonNode style = mapper.readTree(res.getContentAsByteArray());
        assertThat(style.path("stubMarker").asBoolean()).as("lấy từ upstream (stub)").isTrue();
        assertPatched(style);
    }

    @Test
    void darkStyleFallsBackWhenUpstreamFails() throws Exception {
        MockHttpServletResponse res = mvc.perform(get("/api/v1/map/style.json").param("theme", "dark"))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        JsonNode style = mapper.readTree(res.getContentAsByteArray());
        assertThat(style.has("stubMarker")).isFalse();
        assertThat(style.path("name").asText()).isEqualTo("WeatherTwin dark");
        assertPatched(style);
        mvc.perform(get("/api/v1/map/style.json").param("theme", "neon"))
                .andExpect(status().isBadRequest());
    }

    private static void assertPatched(JsonNode style) {
        assertThat(style.path("glyphs").asText()).startsWith("https://tiles.openfreemap.org/");
        assertThat(style.path("sprite").asText()).startsWith("https://tiles.openfreemap.org/");
        assertThat(style.path("sources").path("openmaptiles").path("url").asText()).startsWith("https://tiles.openfreemap.org/");
        int symbols = 0;
        int places = 0;
        boolean refKept = false;
        for (JsonNode layer : style.path("layers")) {
            String id = layer.path("id").asText();
            assertThat(id).isNotEqualTo("boundary_disputed");
            assertThat(layer.path("source-layer").asText()).isNotEqualTo("boundary");
            JsonNode tf = layer.path("layout").path("text-field");
            if (!tf.isMissingNode()) {
                String s = tf.toString();
                if (s.contains("\"ref\"")) {
                    refKept = true;
                } else {
                    assertThat(s).endsWith("\"Trường Sa (Hồ Nam)\",[\"coalesce\",[\"get\",\"name:vi\"],[\"get\",\"name:latin\"],"
                            + "[\"get\",\"name:en\"],[\"get\",\"name\"]]]");
                }
            }
            if ("symbol".equals(layer.path("type").asText())) {
                symbols++;
                assertThat(layer.path("filter").toString()).contains("[\"!\",[\"within\",{\"type\":\"MultiPolygon\"");
                if ("place".equals(layer.path("source-layer").asText())) {
                    places++;
                    // Nhãn "Đặc khu Cát Hải" trùng lặp của OSM bị ẩn.
                    assertThat(layer.path("filter").toString()).contains("[\"match\",[\"id\"],[3694884311],false,true]");
                }
            }
        }
        assertThat(symbols).isGreaterThan(5);
        assertThat(places).isGreaterThan(3);
        assertThat(refKept).isTrue();
    }
}
