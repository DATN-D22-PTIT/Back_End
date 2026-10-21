package com.weather.service2;

import com.weather.security.jwt.JwtTokenProvider;
import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC2.1 + UC2.2. */
class LocationApiTest extends AbstractIntegrationTest {

    @Autowired
    private JwtTokenProvider jwt;
    private final String userId = "64b0000000000000000000a1";

    private String token() {
        return "Bearer " + jwt.generateAccessToken(userId, "s2@example.com", "S2", List.of("USER"));
    }

    @BeforeEach
    void seed() {
        GeoSeed.seed(mongo);
        mongo.getCollection("user_search_histories").deleteMany(new Document());
        mongo.getCollection("user_preferences").deleteMany(new Document());
    }

    @Test
    void resolve_tra_ve_phuong_chua_diem() throws Exception {
        mvc.perform(get("/api/v1/locations/resolve").param("lat", "21.0287").param("lon", "105.8522"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.locationId").value(GeoSeed.COMMUNE))
                .andExpect(jsonPath("$.data.level").value("COMMUNE"))
                .andExpect(jsonPath("$.data.matchedBy").value("CONTAINS"))
                .andExpect(jsonPath("$.data.source").value("GPS"));
    }

    @Test
    void resolve_diem_sat_bien_lay_xa_gan_nhat() throws Exception {
        // Bỏ tỉnh để điểm không nằm trong polygon nào -> lấy xã gần nhất trong bán kính.
        mongo.getCollection("administrative_boundaries").deleteMany(new Document("_id", GeoSeed.PROVINCE));
        mvc.perform(get("/api/v1/locations/resolve").param("lat", "21.03").param("lon", "105.88"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.locationId").value(GeoSeed.COMMUNE))
                .andExpect(jsonPath("$.data.matchedBy").value("NEAREST"));
    }

    @Test
    void resolve_ngoai_viet_nam_tra_422() throws Exception {
        mvc.perform(get("/api/v1/locations/resolve").param("lat", "0").param("lon", "0"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("location.outOfSupportedArea"));
    }

    @Test
    void search_khong_dau_ra_dung_dia_diem() throws Exception {
        mvc.perform(get("/api/v1/locations/search").param("q", "ba dinh"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].locationId").value(GeoSeed.COMMUNE))
                .andExpect(jsonPath("$.data[0].fullName").value("Phường Ba Đình"));
    }

    @Test
    void search_qua_ngan_tra_400() throws Exception {
        mvc.perform(get("/api/v1/locations/search").param("q", "b"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("location.search.query.short"));
    }

    @Test
    void detail_tra_thong_tin_tinh() throws Exception {
        mvc.perform(get("/api/v1/locations/" + GeoSeed.PROVINCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Hà Nội"))
                .andExpect(jsonPath("$.data.level").value("PROVINCE"));
    }

    @Test
    void recent_yeu_cau_dang_nhap() throws Exception {
        mvc.perform(get("/api/v1/locations/recent"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void search_khong_co_ket_qua_tra_mang_rong() throws Exception {
        mvc.perform(get("/api/v1/locations/search").param("q", "zzzzzzqq"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void search_limit_sai_tra_400() throws Exception {
        mvc.perform(get("/api/v1/locations/search").param("q", "ha noi").param("limit", "999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("location.search.limit.invalid"));
    }

    @Test
    void thong_bao_ngoai_viet_nam_dich_tieng_anh() throws Exception {
        mvc.perform(get("/api/v1/locations/resolve").param("lat", "0").param("lon", "0")
                        .header("Accept-Language", "en"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("Forecast is currently supported within Vietnam only"));
    }

    @Test
    void recent_them_liet_ke_upsert_va_xoa() throws Exception {
        String auth = token();
        mvc.perform(post("/api/v1/locations/recent").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"locationId\":\"" + GeoSeed.COMMUNE + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/locations/recent").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"locationId\":\"" + GeoSeed.PROVINCE + "\"}"))
                .andExpect(status().isOk());
        // Ghi lại cùng location -> upsert, không tăng số lượng.
        mvc.perform(post("/api/v1/locations/recent").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"locationId\":\"" + GeoSeed.COMMUNE + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/locations/recent").header("Authorization", auth))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].locationId").value(GeoSeed.COMMUNE));
        mvc.perform(delete("/api/v1/locations/recent/" + GeoSeed.COMMUNE).header("Authorization", auth))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/locations/recent").header("Authorization", auth))
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void recent_luu_rieng_tu_khoa_va_dia_diem_da_chon() throws Exception {
        String auth = token();
        // FE gửi kèm từ khóa đã gõ: lưu query riêng, địa điểm ở regionCode + placeName.
        mvc.perform(post("/api/v1/locations/recent").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locationId\":\"" + GeoSeed.COMMUNE + "\",\"query\":\"  ba dinh \"}"))
                .andExpect(status().isOk());
        Document doc = mongo.getCollection("user_search_histories").find(new Document("regionCode", GeoSeed.COMMUNE)).first();
        assertThat(doc.getString("userId")).isEqualTo(userId);
        assertThat(doc.getString("query")).isEqualTo("ba dinh");
        assertThat(doc.getString("placeName")).isEqualTo("Phường Ba Đình");

        // Chọn lại cùng địa điểm không qua tìm kiếm (body cũ chỉ có locationId): giữ từ khóa đã lưu.
        mvc.perform(post("/api/v1/locations/recent").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"locationId\":\"" + GeoSeed.COMMUNE + "\"}"))
                .andExpect(status().isOk());
        assertThat(mongo.getCollection("user_search_histories").find(new Document("regionCode", GeoSeed.COMMUNE)).first()
                .getString("query")).isEqualTo("ba dinh");

        // Mục mới không có từ khóa: query = tên địa điểm (validator yêu cầu không rỗng).
        mvc.perform(post("/api/v1/locations/recent").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"locationId\":\"" + GeoSeed.PROVINCE + "\"}"))
                .andExpect(status().isOk());
        assertThat(mongo.getCollection("user_search_histories").find(new Document("regionCode", GeoSeed.PROVINCE)).first()
                .getString("query")).isEqualTo("Thành phố Hà Nội");

        mvc.perform(get("/api/v1/locations/recent").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].locationId").value(GeoSeed.PROVINCE))
                .andExpect(jsonPath("$.data[1].locationId").value(GeoSeed.COMMUNE))
                .andExpect(jsonPath("$.data[1].name").value("Ba Đình"))
                .andExpect(jsonPath("$.data[1].query").value("ba dinh"));
    }

    @Test
    void recent_tu_khoa_qua_dai_tra_400() throws Exception {
        mvc.perform(post("/api/v1/locations/recent").header("Authorization", token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locationId\":\"" + GeoSeed.COMMUNE + "\",\"query\":\"" + "x".repeat(101) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.query").value("Từ khóa tìm kiếm tối đa 100 ký tự"));
    }

    @Test
    void recent_dia_diem_khong_ton_tai_tra_404() throws Exception {
        mvc.perform(post("/api/v1/locations/recent").header("Authorization", token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"locationId\":\"99999\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("location.detail.notFound"));
    }

    @Test
    void current_tra_vi_tri_mac_dinh_cua_user() throws Exception {
        mongo.getCollection("user_preferences").insertOne(new Document("_id", userId)
                .append("defaultRegionCode", GeoSeed.COMMUNE).append("updatedAt", new Date()));
        mvc.perform(get("/api/v1/locations/current").header("Authorization", token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.locationId").value(GeoSeed.COMMUNE))
                .andExpect(jsonPath("$.data.source").value("DEFAULT"));
    }

    @Test
    void current_chua_co_vi_tri_mac_dinh_tra_204() throws Exception {
        mvc.perform(get("/api/v1/locations/current").header("Authorization", token()))
                .andExpect(status().isNoContent());
    }
}
