package com.weather.service1;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.util.SovereigntyUtils;
import com.weather.service1.support.AbstractIntegrationTest;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GeoApiTest extends AbstractIntegrationTest {

    @Autowired
    ObjectMapper mapper;

    // ------------------------------------------------------------------ reverse

    @Test
    void reverseHanoi() throws Exception {
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "21.0287").param("lon", "105.8522"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.insideVietnam").value(true))
                .andExpect(jsonPath("$.data.specialZone").value(nullValue()))
                .andExpect(jsonPath("$.data.province.code").value("01"))
                .andExpect(jsonPath("$.data.province.name").value("Hà Nội"))
                .andExpect(jsonPath("$.data.commune.code").value("00070"))
                .andExpect(jsonPath("$.data.commune.fullName").value("Phường Hoàn Kiếm"))
                .andExpect(jsonPath("$.data.commune.unitType").value("Phường"))
                .andExpect(jsonPath("$.data.address").value("Hồ Hoàn Kiếm, 1 Đinh Tiên Hoàng"))
                .andExpect(jsonPath("$.data.displayName").value("Hồ Hoàn Kiếm, 1 Đinh Tiên Hoàng, Phường Hoàn Kiếm, TP. Hà Nội"));
    }

    @Test
    void reverseHoChiMinhCity() throws Exception {
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "10.7725").param("lon", "106.6981"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.province.code").value("79"))
                .andExpect(jsonPath("$.data.commune.code").value("26743"));
    }

    @Test
    void reverseHoangSaSeaPoint() throws Exception {
        int before = STUB.nominatimCalls.get();
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "16.5").param("lon", "112.3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.insideVietnam").value(true))
                .andExpect(jsonPath("$.data.specialZone").value("HOANG_SA"))
                .andExpect(jsonPath("$.data.province.code").value("48"))
                .andExpect(jsonPath("$.data.province.name").value("Đà Nẵng"))
                .andExpect(jsonPath("$.data.commune.code").value("20333"))
                .andExpect(jsonPath("$.data.commune.fullName").value("Đặc khu Hoàng Sa"))
                .andExpect(jsonPath("$.data.address").value(nullValue()))
                .andExpect(jsonPath("$.data.displayName").value("Đặc khu Hoàng Sa, TP. Đà Nẵng"));
        assertThat(STUB.nominatimCalls.get()).as("không gọi Nominatim trong vùng đặc khu").isEqualTo(before);
    }

    @Test
    void reverseTruongSaSeaPoint() throws Exception {
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "10.38").param("lon", "114.35"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.specialZone").value("TRUONG_SA"))
                .andExpect(jsonPath("$.data.province.code").value("56"))
                .andExpect(jsonPath("$.data.province.name").value("Khánh Hòa"))
                .andExpect(jsonPath("$.data.commune.code").value("22736"))
                .andExpect(jsonPath("$.data.address").value(nullValue()))
                .andExpect(jsonPath("$.data.displayName").value("Đặc khu Trường Sa, tỉnh Khánh Hòa"));
    }

    @Test
    void reverseOutsideVietnam() throws Exception {
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "17.97").param("lon", "102.6"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.insideVietnam").value(false))
                .andExpect(jsonPath("$.data.province").value(nullValue()))
                .andExpect(jsonPath("$.data.commune").value(nullValue()))
                .andExpect(jsonPath("$.data.address").value(nullValue()));
    }

    @Test
    void reverseCoastalWaterFallsBackToNearestCommune() throws Exception {
        // Giữa Vịnh Hạ Long (ngoài ranh giới xã đã đơn giản hóa) vẫn thuộc Quảng Ninh.
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "20.9101").param("lon", "107.1839"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.insideVietnam").value(true))
                .andExpect(jsonPath("$.data.province.code").value("22"))
                .andExpect(jsonPath("$.data.commune.code").exists())
                .andExpect(jsonPath("$.data.address").value(nullValue()));
        // Điểm trên đất Trung Quốc sát biên giới: không được gán cho xã Việt Nam gần nhất.
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "21.545").param("lon", "107.965"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.insideVietnam").value(false))
                .andExpect(jsonPath("$.data.province").value(nullValue()));
    }

    @Test
    void reverseSeaCloserToForeignCoastIsOutsideVietnam() throws Exception {
        int before = STUB.nominatimCalls.get();
        // Ngoài khơi Hà Tiên nhưng sát bờ Kep (Campuchia): ~3 km tới bờ Campuchia, ~14 km tới xã Việt Nam gần nhất
        // (vẫn trong bán kính ven bờ 22 km). Trước đây bị gán cho xã Việt Nam vì Nominatim không trả quốc gia trên biển.
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "10.45").param("lon", "104.30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.insideVietnam").value(false))
                .andExpect(jsonPath("$.data.province").value(nullValue()))
                .andExpect(jsonPath("$.data.commune").value(nullValue()))
                .andExpect(jsonPath("$.data.weather").value(nullValue()));
        // Vịnh Bắc Bộ phía đông Móng Cái, sát Phòng Thành Cảng (Trung Quốc): ~6 km tới bờ Trung Quốc, ~11 km tới Móng Cái.
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "21.45").param("lon", "108.20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.insideVietnam").value(false))
                .andExpect(jsonPath("$.data.province").value(nullValue()))
                .andExpect(jsonPath("$.data.commune").value(nullValue()));
        assertThat(STUB.nominatimCalls.get()).as("điểm gần bờ nước ngoài không cần hỏi Nominatim").isEqualTo(before);
    }

    @Test
    void reverseVietnameseCoastalAndIslandWatersStayVietnamese() throws Exception {
        // Biển ngay ngoài TP. Hà Tiên: gần xã Việt Nam (~0,6 km) hơn bờ Campuchia (~9 km).
        expectSeaCommune("10.36", "104.44", "91", "30769");
        // Ngoài khơi Cô Tô, Bạch Long Vĩ, Côn Đảo: không có bờ nước ngoài trong 22 km.
        expectSeaCommune("20.95", "107.80", "22", "07192");
        expectSeaCommune("20.10", "107.75", "31", "11948");
        expectSeaCommune("8.60", "106.70", "79", "26732");
        // Hoàng Sa / Trường Sa không đổi: luôn thuộc đặc khu, không hỏi Nominatim (dữ liệu bờ nước ngoài không chứa yêu sách nào).
        int before = STUB.nominatimCalls.get();
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "16.83").param("lon", "112.34"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.insideVietnam").value(true))
                .andExpect(jsonPath("$.data.specialZone").value("HOANG_SA"))
                .andExpect(jsonPath("$.data.commune.code").value("20333"))
                .andExpect(jsonPath("$.data.displayName").value("Đặc khu Hoàng Sa, TP. Đà Nẵng"));
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "8.64").param("lon", "111.92"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.insideVietnam").value(true))
                .andExpect(jsonPath("$.data.specialZone").value("TRUONG_SA"))
                .andExpect(jsonPath("$.data.commune.code").value("22736"))
                .andExpect(jsonPath("$.data.displayName").value("Đặc khu Trường Sa, tỉnh Khánh Hòa"));
        assertThat(STUB.nominatimCalls.get()).isEqualTo(before);
    }

    private void expectSeaCommune(String lat, String lon, String provinceCode, String communeCode) throws Exception {
        mvc.perform(get("/api/v1/geo/reverse").param("lat", lat).param("lon", lon))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.insideVietnam").value(true))
                .andExpect(jsonPath("$.data.specialZone").value(nullValue()))
                .andExpect(jsonPath("$.data.province.code").value(provinceCode))
                .andExpect(jsonPath("$.data.commune.code").value(communeCode))
                .andExpect(jsonPath("$.data.address").value(nullValue()));
    }

    @Test
    void reverseUsesQuarterWhenNoRoad() throws Exception {
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "21.0345").param("lon", "105.8510"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.province.code").value("01"))
                .andExpect(jsonPath("$.data.address").value("Khu phố cổ"));
    }

    @Test
    void reverseValidation() throws Exception {
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "95").param("lon", "105"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "21"))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ search

    @Test
    void suggestHaNoiReturnsProvinceFirst() throws Exception {
        mvc.perform(get("/api/v1/geo/search/suggest").param("q", "ha noi"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value("province:01"))
                .andExpect(jsonPath("$.data.items[0].type").value("PROVINCE"))
                .andExpect(jsonPath("$.data.items[0].name").value("Hà Nội"))
                .andExpect(jsonPath("$.data.items[0].source").value("LOCAL"));
    }

    @Test
    void suggestHoanKiemReturnsCommune() throws Exception {
        JsonNode items = items(mvc.perform(get("/api/v1/geo/search/suggest").param("q", "hoan kiem"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(items.get(0).path("type").asText()).isEqualTo("COMMUNE");
        assertThat(items.get(0).path("communeCode").asText()).isEqualTo("00070");
        assertThat(items.get(0).path("name").asText()).isEqualTo("Phường Hoàn Kiếm");
        assertThat(items.get(0).path("subtitle").asText()).isEqualTo("TP. Hà Nội");
    }

    @Test
    void suggestTruongSaOnlyVietnameseResults() throws Exception {
        JsonNode items = items(mvc.perform(get("/api/v1/geo/search/suggest").param("q", "Trường Sa"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(items.size()).isGreaterThan(0);
        assertAllClean(items);
        assertThat(items.findValuesAsText("id")).contains("commune:22736");
        JsonNode ts = find(items, "commune:22736");
        assertThat(ts.path("name").asText() + ", " + ts.path("subtitle").asText()).isEqualTo("Đặc khu Trường Sa, tỉnh Khánh Hòa");
        // Kết quả Photon ở Philippines (countrycode PH) bị loại.
        assertThat(items.findValuesAsText("name")).doesNotContain("Trường Sa Hotel");
    }

    @Test
    void suggestPhuLamFiltersForeignIslandLabels() throws Exception {
        JsonNode items = items(mvc.perform(get("/api/v1/geo/search/suggest").param("q", "phu lam").param("limit", "20"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertAllClean(items);
        assertThat(items.findValuesAsText("name")).noneMatch(n -> n.contains("Woody") || n.contains("Sansha"));
        // Kết quả ngoài hợp lệ được gắn phụ đề từ ranh giới của hệ thống.
        JsonNode market = null;
        for (JsonNode i : items) {
            if (i.path("name").asText().equals("Chợ Phú Lâm")) {
                market = i;
            }
        }
        assertThat(market).isNotNull();
        assertThat(market.path("source").asText()).isEqualTo("PHOTON");
        assertThat(market.path("provinceCode").asText()).isEqualTo("79");
        assertThat(market.path("subtitle").asText()).endsWith("TP. Hồ Chí Minh");
    }

    @Test
    void suggestArchipelagoLabelsReturnSpecialZones() throws Exception {
        JsonNode hs = items(mvc.perform(get("/api/v1/geo/search/suggest").param("q", "Quần đảo Hoàng Sa"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(hs.get(0).path("id").asText()).isEqualTo("commune:20333");
        JsonNode ts = items(mvc.perform(get("/api/v1/geo/search/suggest").param("q", "quan dao truong"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(ts.get(0).path("id").asText()).isEqualTo("commune:22736");
        JsonNode hd = items(mvc.perform(get("/api/v1/geo/search/suggest").param("q", "huyện đảo Trường Sa"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(hd.get(0).path("id").asText()).isEqualTo("commune:22736");
    }

    @Test
    void suggestLocalOnlyDoesNotCallPhoton() throws Exception {
        int before = STUB.photonCalls.get();
        JsonNode items = items(mvc.perform(get("/api/v1/geo/search/suggest").param("q", "ben thanh").param("source", "local"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(STUB.photonCalls.get()).isEqualTo(before);
        assertThat(items.size()).isGreaterThan(0);
        assertThat(items.findValuesAsText("source")).containsOnly("LOCAL");
        mvc.perform(get("/api/v1/geo/search/suggest").param("q", "ben thanh").param("source", "x"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void suggestDropsNoisyExternalNames() throws Exception {
        JsonNode items = items(mvc.perform(get("/api/v1/geo/search/suggest").param("q", "noisy"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(items.findValuesAsText("name")).contains("Quán noisy sạch")
                .noneMatch(n -> n.contains("0944671959") || n.contains("0912 345 678"));
    }

    @Test
    void sovereigntyBlocksSinoVietnameseNames() {
        assertThat(SovereigntyUtils.isClean("Thành phố Tam Sa, Hải Nam")).isFalse();
        assertThat(SovereigntyUtils.isClean("Quần đảo Tây Sa")).isFalse();
        assertThat(SovereigntyUtils.isClean("Quần đảo Nam Sa")).isFalse();
        assertThat(SovereigntyUtils.isClean("Đảo Vĩnh Hưng")).isFalse();
        assertThat(SovereigntyUtils.isClean("Tây Sa Huỳnh")).isTrue();
        assertThat(SovereigntyUtils.isClean("Xã Nậm Sa")).isTrue();
        assertThat(SovereigntyUtils.isClean("Phường Vĩnh Hưng")).isTrue();
        assertThat(SovereigntyUtils.isClean("Xã Hải Nam")).isTrue();
    }

    @Test
    void suggestTooShortReturnsEmpty() throws Exception {
        mvc.perform(get("/api/v1/geo/search/suggest").param("q", "a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));
    }

    @Test
    void fullSearchUsesNominatimAndDropsAdminAndIslandLabels() throws Exception {
        JsonNode items = items(mvc.perform(get("/api/v1/geo/search").param("q", "banh mi huynh hoa"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertAllClean(items);
        JsonNode market = null;
        for (JsonNode i : items) {
            if ("NOMINATIM".equals(i.path("source").asText()) && i.path("name").asText().equals("Bánh mì Huỳnh Hoa")) {
                market = i;
            }
        }
        assertThat(market).isNotNull();
        assertThat(market.path("subtitle").asText()).startsWith("Lê Thị Riêng, Phường ").endsWith(", TP. Hồ Chí Minh");
        assertThat(market.path("bbox").size()).isEqualTo(4);
        // Kết quả Nominatim nằm trong vùng Hoàng Sa được thay bằng đặc khu của hệ thống.
        assertThat(items.findValuesAsText("id")).contains("commune:20333");
        assertThat(items.findValuesAsText("name")).doesNotContain("Quận 1");
    }

    // ------------------------------------------------------------------ my-location

    @Test
    void errorsFollowAcceptLanguage() throws Exception {
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "95").param("lon", "105"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("geo.coords.invalid"))
                .andExpect(jsonPath("$.message").value("Tọa độ không hợp lệ: lat phải trong [-90, 90], lon trong [-180, 180]"));
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "95").param("lon", "105").header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("geo.coords.invalid"))
                .andExpect(jsonPath("$.message").value("Invalid coordinates: lat must be in [-90, 90], lon in [-180, 180]"));
        mvc.perform(post("/api/v1/geo/my-location").contentType(MediaType.APPLICATION_JSON).content("{\"lat\":95,\"lon\":105}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.lat").value("Vĩ độ phải trong khoảng -90 đến 90"));
        mvc.perform(post("/api/v1/geo/my-location").contentType(MediaType.APPLICATION_JSON).content("{\"lat\":95,\"lon\":105}")
                        .header("Accept-Language", "en-US,en;q=0.9"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"))
                .andExpect(jsonPath("$.errors.lat").value("Latitude must be between -90 and 90"));
    }

    @Test
    void landmarkCategoryFollowsAcceptLanguage() throws Exception {
        // Gọi cả nhánh có cache (source=all): khóa cache phải tách theo ngôn ngữ.
        for (String source : new String[]{"local", "all"}) {
            JsonNode vi = find(items(mvc.perform(get("/api/v1/geo/search/suggest").param("q", "ho hoan kiem").param("source", source))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray()), "landmark:ho-hoan-kiem");
            JsonNode en = find(items(mvc.perform(get("/api/v1/geo/search/suggest").param("q", "ho hoan kiem").param("source", source)
                            .header("Accept-Language", "en"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray()), "landmark:ho-hoan-kiem");
            assertThat(vi.path("subtitle").asText()).as(source).isEqualTo("Danh lam thắng cảnh · Phường Hoàn Kiếm, TP. Hà Nội");
            // Tên địa danh / xã / tỉnh là dữ liệu, giữ tiếng Việt.
            assertThat(en.path("name").asText()).isEqualTo("Hồ Hoàn Kiếm");
            assertThat(en.path("subtitle").asText()).as(source).isEqualTo("Scenic spot · Phường Hoàn Kiếm, TP. Hà Nội");
        }
    }

    @Test
    void myLocationValidation() throws Exception {
        mvc.perform(post("/api/v1/geo/my-location").contentType(MediaType.APPLICATION_JSON).content("{\"lat\":95,\"lon\":105}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.lat").exists());
        mvc.perform(post("/api/v1/geo/my-location").contentType(MediaType.APPLICATION_JSON).content("{\"lat\":21,\"lon\":-181}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/geo/my-location").contentType(MediaType.APPLICATION_JSON).content("{\"lat\":21}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/geo/my-location").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lat\":21,\"lon\":105,\"source\":\"WIFI\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void myLocationPersistsLatestPerUser() throws Exception {
        String body = "{\"lat\":21.0287,\"lon\":105.8522,\"accuracy\":12.5,\"source\":\"GPS\"}";
        mvc.perform(post("/api/v1/geo/my-location").contentType(MediaType.APPLICATION_JSON).content(body)
                        .header(AUTHORIZATION, bearer("65f000000000000000000001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.province.code").value("01"))
                .andExpect(jsonPath("$.data.commune.code").value("00070"));
        mvc.perform(post("/api/v1/geo/my-location").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lat\":10.7725,\"lon\":106.6981}")
                        .header(AUTHORIZATION, bearer("65f000000000000000000001")))
                .andExpect(status().isOk());
        var coll = mongo.getCollection("user_location_contexts");
        assertThat(coll.countDocuments(new Document("userId", "65f000000000000000000001"))).isEqualTo(1);
        Document doc = coll.find(new Document("userId", "65f000000000000000000001")).first();
        assertThat(doc.getString("regionCode")).isEqualTo("79");
        assertThat(doc.getString("communeCode")).isEqualTo("26743");
        assertThat(doc.getString("source")).isEqualTo("GPS");
        assertThat(doc.get("location", Document.class).getList("coordinates", Double.class)).containsExactly(106.6981, 10.7725);
        assertThat(doc.getDate("createdAt")).isNotNull();
        assertThat(doc.getDate("updatedAt")).isNotNull();
    }

    @Test
    void myLocationAnonymousGetsSessionId() throws Exception {
        String sid = mvc.perform(post("/api/v1/geo/my-location").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lat\":16.5,\"lon\":112.3,\"source\":\"MANUAL\"}"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Session-Id"))
                .andExpect(jsonPath("$.data.specialZone").value("HOANG_SA"))
                .andReturn().getResponse().getHeader("X-Session-Id");
        Document doc = mongo.getCollection("user_location_contexts").find(new Document("sessionId", sid)).first();
        assertThat(doc).isNotNull();
        assertThat(doc.get("userId")).isNull();
        assertThat(doc.getString("regionCode")).isEqualTo("48");
        assertThat(doc.getString("communeCode")).isEqualTo("20333");
        assertThat(doc.getString("displayName")).isEqualTo("Đặc khu Hoàng Sa, TP. Đà Nẵng");
    }

    private JsonNode items(byte[] body) throws Exception {
        return mapper.readTree(body).path("data").path("items");
    }

    private static JsonNode find(JsonNode items, String id) {
        for (JsonNode i : items) {
            if (id.equals(i.path("id").asText())) {
                return i;
            }
        }
        return null;
    }

    private static void assertAllClean(JsonNode items) {
        for (JsonNode i : items) {
            assertThat(SovereigntyUtils.isClean(i.path("name").asText())).as("name %s", i).isTrue();
            assertThat(SovereigntyUtils.isClean(i.path("subtitle").asText())).as("subtitle %s", i).isTrue();
            assertThat(i.path("name").asText()).doesNotContain("Spratly", "Paracel", "Nansha", "Sansha");
        }
    }
}
