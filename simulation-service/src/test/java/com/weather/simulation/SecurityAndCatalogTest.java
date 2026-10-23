package com.weather.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.weather.simulation.support.AbstractIntegrationTest;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phân quyền (RESEARCHER / ADMIN, USER bị chặn), mã lỗi xác thực, danh mục tham số / giới hạn / vùng khí hậu. */
class SecurityAndCatalogTest extends AbstractIntegrationTest {

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.issuer}")
    private String issuer;

    @Test
    void thieu_token_401_user_403_researcher_va_admin_duoc_phep() throws Exception {
        mvc.perform(get("/api/v1/simulation/params"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.unauthorized"));
        mvc.perform(get("/api/v1/simulation/params").header("Authorization", user()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.forbidden"));
        mvc.perform(get("/api/v1/data/sources").header("Authorization", user()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/simulation/params").header("Authorization", researcher()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/simulation/params").header("Authorization", admin()))
                .andExpect(status().isOk());
    }

    @Test
    void token_het_han_403_auth_token_expired() throws Exception {
        long now = System.currentTimeMillis();
        String expired = Jwts.builder()
                .setSubject(RESEARCHER_ID)
                .setIssuer(issuer)
                .claim("roles", List.of("RESEARCHER"))
                .setIssuedAt(new Date(now - 120_000))
                .setExpiration(new Date(now - 60_000))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
                .compact();
        mvc.perform(get("/api/v1/simulation/limits").header("Authorization", "Bearer " + expired))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("auth.token.expired"));
        mvc.perform(get("/api/v1/simulation/limits").header("Authorization", "Bearer abc.def.ghi"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ghi_module5_chi_admin() throws Exception {
        String body = toJson(map("code", "MY_SOURCE", "name", "Nguồn thử", "type", "MANUAL", "connectionMethod", "MANUAL"));
        mvc.perform(post("/api/v1/data/sources").header("Authorization", researcher())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.forbidden"));
        mvc.perform(post("/api/v1/data/sources").header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    @Test
    void params_limits_tu_cau_hinh() throws Exception {
        mvc.perform(get("/api/v1/simulation/params").header("Authorization", researcher()))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(6))
                .andExpect(jsonPath("$.data[0].key").value("temperature"))
                .andExpect(jsonPath("$.data[0].kind").value("DELTA"))
                .andExpect(jsonPath("$.data[0].min").value(-10.0))
                .andExpect(jsonPath("$.data[0].max").value(10.0))
                .andExpect(jsonPath("$.data[0].step").value(0.5))
                .andExpect(jsonPath("$.data[2].key").value("precipitation"))
                .andExpect(jsonPath("$.data[2].kind").value("PERCENT"))
                .andExpect(jsonPath("$.data[2].min").value(-100.0))
                .andExpect(jsonPath("$.data[2].max").value(200.0));
        mvc.perform(get("/api/v1/simulation/limits").header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.maxHours").value(72))
                .andExpect(jsonPath("$.data.maxPastDays").value(7))
                .andExpect(jsonPath("$.data.maxFutureDays").value(7))
                .andExpect(jsonPath("$.data.maxRegions").value(34));
    }

    @Test
    void bay_vung_khi_hau_moi_tinh_dung_mot_vung() throws Exception {
        JsonNode data = body(mvc.perform(get("/api/v1/simulation/zones").header("Authorization", researcher()))
                .andExpect(status().isOk()).andReturn()).path("data");
        assertThat(data).hasSize(7);
        List<String> codes = new java.util.ArrayList<>();
        data.forEach(z -> codes.add(z.path("code").asText()));
        assertThat(codes).containsExactly("B1", "B2", "B3", "B4", "N1", "N2", "N3");
        Set<String> provinces = new HashSet<>();
        int total = 0;
        for (JsonNode z : data) {
            for (JsonNode c : z.path("regionCodes")) {
                provinces.add(c.asText());
                total++;
            }
        }
        assertThat(total).isEqualTo(34);
        assertThat(provinces).hasSize(34).contains("01", "79", "46", "66");
        assertThat(data.get(2).path("name").asText()).isEqualTo("Đồng bằng Bắc Bộ");
        assertThat(data.get(2).path("regionCodes").toString()).contains("\"01\"", "\"31\"", "\"33\"", "\"37\"");
    }

    @Test
    void zones_khop_34_tinh_trong_geojson() throws Exception {
        // Mọi mã tỉnh của seed vùng khí hậu phải có trong database/mongodb/data/provinces-34.geojson.
        java.nio.file.Path geo = java.nio.file.Paths.get("..", "database", "mongodb", "data", "provinces-34.geojson");
        if (!java.nio.file.Files.exists(geo)) {
            return;
        }
        JsonNode fc = json.readTree(geo.toFile());
        Set<String> geoCodes = new HashSet<>();
        fc.path("features").forEach(f -> geoCodes.add(f.path("properties").path("ma_tinh").asText()));
        JsonNode data = body(mvc.perform(get("/api/v1/simulation/zones").header("Authorization", researcher()))
                .andReturn()).path("data");
        Set<String> zoneCodes = new HashSet<>();
        data.forEach(z -> z.path("regionCodes").forEach(c -> zoneCodes.add(c.asText())));
        assertThat(zoneCodes).isEqualTo(geoCodes);
    }
}
