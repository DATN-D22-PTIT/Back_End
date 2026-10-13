package com.weather.service1;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.support.AbstractIntegrationTest;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.util.zip.GZIPInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BoundaryApiTest extends AbstractIntegrationTest {

    @Autowired
    ObjectMapper mapper;

    @Test
    void seederLoadsBoundariesIntoMongo() {
        var coll = mongo.getCollection("administrative_boundaries");
        assertThat(coll.countDocuments(new Document("level", "PROVINCE"))).isEqualTo(34);
        assertThat(coll.countDocuments(new Document("level", "COMMUNE"))).isEqualTo(3321);
        assertThat(mongo.getCollection("landmarks").countDocuments()).isEqualTo(150);
        assertThat(mongo.getCollection("weather_layer_configs").countDocuments()).isEqualTo(12);
        Document info = mongo.getDb().listCollections().filter(new Document("name", "weather_grid_data")).first();
        assertThat(info).isNotNull();
        assertThat(info.getString("type")).isEqualTo("timeseries");
        assertThat(coll.listIndexes().map(d -> d.getString("name")).into(new java.util.ArrayList<>()))
                .contains("geo_boundaries_geometry", "ix_boundaries_parent", "ix_boundaries_search", "ix_boundaries_level");
        assertThat(mongo.getCollection("user_location_contexts").listIndexes().map(d -> d.getString("name"))
                .into(new java.util.ArrayList<>())).contains("geo_location_ctx", "ix_location_user", "ttl_location_ctx");
        assertThat(mongo.getCollection("landmarks").listIndexes().map(d -> d.getString("name"))
                .into(new java.util.ArrayList<>())).contains("geo_landmarks_location", "ix_landmarks_search");
        assertThat(mongo.getCollection("grid_points").countDocuments()).isGreaterThan(100);
        Document hs = coll.find(new Document("_id", "20333")).first();
        assertThat(hs.getString("fullName")).isEqualTo("Đặc khu Hoàng Sa");
        assertThat(hs.getString("parentCode")).isEqualTo("48");
    }

    @Test
    void provincesPlainJson() throws Exception {
        MockHttpServletResponse res = mvc.perform(get("/api/v1/map/boundaries/provinces"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith("application/geo+json")))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=86400")))
                .andExpect(header().exists("ETag"))
                .andReturn().getResponse();
        assertThat(res.getHeader("Content-Encoding")).isNull();
        JsonNode fc = mapper.readTree(res.getContentAsByteArray());
        assertThat(fc.path("features").size()).isEqualTo(34);
        JsonNode props = fc.path("features").get(0).path("properties");
        assertThat(props.has("code")).isTrue();
        assertThat(props.has("region")).isTrue();
        assertThat(props.path("mergedFrom").isArray()).isTrue();
        assertThat(props.path("centroid").size()).isEqualTo(2);
    }

    @Test
    void provincesGzipAndEtag() throws Exception {
        MockHttpServletResponse res = mvc.perform(get("/api/v1/map/boundaries/provinces").header("Accept-Encoding", "gzip, deflate, br"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Encoding", "gzip"))
                .andExpect(header().string("Vary", org.hamcrest.Matchers.containsString("Accept-Encoding")))
                .andReturn().getResponse();
        byte[] unzipped = new GZIPInputStream(new ByteArrayInputStream(res.getContentAsByteArray())).readAllBytes();
        assertThat(mapper.readTree(unzipped).path("features").size()).isEqualTo(34);

        String etag = res.getHeader("ETag");
        assertThat(etag).isNotBlank();
        mvc.perform(get("/api/v1/map/boundaries/provinces").header("Accept-Encoding", "gzip").header("If-None-Match", etag))
                .andExpect(status().isNotModified());
        mvc.perform(get("/api/v1/map/boundaries/provinces").header("If-None-Match", "\"khac\""))
                .andExpect(status().isOk());
    }

    @Test
    void communesOfHanoi() throws Exception {
        MockHttpServletResponse res = mvc.perform(get("/api/v1/map/boundaries/provinces/01/communes"))
                .andExpect(status().isOk()).andReturn().getResponse();
        JsonNode fc = mapper.readTree(res.getContentAsByteArray());
        assertThat(fc.path("features").size()).isGreaterThan(0);
        JsonNode p = fc.path("features").get(0).path("properties");
        assertThat(p.path("provinceCode").asText()).isEqualTo("01");
        assertThat(p.path("unitType").asText()).isIn("Xã", "Phường", "Đặc khu");
        assertThat(p.has("fullName")).isTrue();
        assertThat(p.path("centroid").size()).isEqualTo(2);
    }

    @Test
    void unknownProvinceCommunesIs404ApiResponse() throws Exception {
        mvc.perform(get("/api/v1/map/boundaries/provinces/99/communes"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void boundaryDetail() throws Exception {
        mvc.perform(get("/api/v1/map/boundaries/01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.code").value("01"))
                .andExpect(jsonPath("$.data.name").value("Hà Nội"))
                .andExpect(jsonPath("$.data.level").value("PROVINCE"))
                .andExpect(jsonPath("$.data.bbox.length()").value(4))
                .andExpect(jsonPath("$.data.centroid.length()").value(2))
                .andExpect(jsonPath("$.data.geometry").doesNotExist());
        mvc.perform(get("/api/v1/map/boundaries/00070"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Phường Hoàn Kiếm"))
                .andExpect(jsonPath("$.data.level").value("COMMUNE"))
                .andExpect(jsonPath("$.data.parentCode").value("01"))
                .andExpect(jsonPath("$.data.parentName").value("Hà Nội"));
        mvc.perform(get("/api/v1/map/boundaries/22736"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Đặc khu Trường Sa"))
                .andExpect(jsonPath("$.data.parentName").value("Khánh Hòa"));
        mvc.perform(get("/api/v1/map/boundaries/77777"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
    }
}
