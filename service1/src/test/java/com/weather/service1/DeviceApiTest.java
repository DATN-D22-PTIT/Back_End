package com.weather.service1;

import com.weather.service1.support.AbstractIntegrationTest;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Đăng ký thiết bị nhận thông báo đẩy (app mobile): bắt buộc đăng nhập, token chuyển chủ khi người khác đăng ký, chỉ chủ mới
 * bỏ được, giữ tối đa app.notification.push.max-devices-per-user thiết bị. Không cấu hình Firebase: pushAvailable = false.
 */
class DeviceApiTest extends AbstractIntegrationTest {

    private static final String DEVICES = "/api/v1/notifications/devices";

    @BeforeEach
    void clean() {
        mongo.getCollection("user_devices").deleteMany(new Document());
    }

    private String body(String token, String platform, String locale) {
        return "{\"token\":\"" + token + "\",\"platform\":\"" + platform + "\""
                + (locale == null ? "" : ",\"locale\":\"" + locale + "\"") + ",\"appVersion\":\"1.2.0\"}";
    }

    private void register(String user, String token) throws Exception {
        mvc.perform(post(DEVICES).header(AUTHORIZATION, bearer(user)).contentType(MediaType.APPLICATION_JSON)
                        .content(body(token, "ANDROID", "vi")))
                .andExpect(status().isOk());
    }

    private Document device(String token) {
        return mongo.getCollection("user_devices").find(new Document("token", token)).first();
    }

    @Test
    void dang_ky_lam_moi_va_chuyen_chu_token() throws Exception {
        mvc.perform(post(DEVICES).header(AUTHORIZATION, bearer("dv-u1")).contentType(MediaType.APPLICATION_JSON)
                        .content(body("tok:A_1-x", "IOS", "en")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.platform").value("IOS"))
                .andExpect(jsonPath("$.data.locale").value("en"))
                .andExpect(jsonPath("$.data.appVersion").value("1.2.0"))
                .andExpect(jsonPath("$.data.registeredAt").isNotEmpty())
                .andExpect(jsonPath("$.data.pushAvailable").value(false));
        Document first = device("tok:A_1-x");
        assertThat(first.getString("userId")).isEqualTo("dv-u1");

        register("dv-u2", "tok:A_1-x");                                 // máy dùng chung: token chuyển sang người mới
        assertThat(mongo.getCollection("user_devices").countDocuments()).isEqualTo(1);
        Document moved = device("tok:A_1-x");
        assertThat(moved.getString("userId")).isEqualTo("dv-u2");
        assertThat(moved.getString("platform")).isEqualTo("ANDROID");
        assertThat(moved.getDate("createdAt")).isEqualTo(first.getDate("createdAt"));

        mvc.perform(delete(DEVICES + "/tok:A_1-x").header(AUTHORIZATION, bearer("dv-u1")))   // không phải chủ: không xóa
                .andExpect(status().isOk());
        assertThat(device("tok:A_1-x")).isNotNull();
        mvc.perform(delete(DEVICES + "/tok:A_1-x").header(AUTHORIZATION, bearer("dv-u2")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("notification.device.unregistered"));
        assertThat(device("tok:A_1-x")).isNull();
        mvc.perform(delete(DEVICES + "/tok:A_1-x").header(AUTHORIZATION, bearer("dv-u2")))   // gọi lại vẫn thành công
                .andExpect(status().isOk());
    }

    @Test
    void giu_toi_da_10_thiet_bi_gan_nhat() throws Exception {
        for (int i = 0; i < 11; i++) {
            register("dv-u3", "tok-" + i);
        }
        assertThat(mongo.getCollection("user_devices").countDocuments(new Document("userId", "dv-u3"))).isEqualTo(10);
        assertThat(device("tok-0")).isNull();
        assertThat(device("tok-10")).isNotNull();
    }

    @Test
    void kiem_tra_dau_vao_va_dang_nhap() throws Exception {
        mvc.perform(post(DEVICES).contentType(MediaType.APPLICATION_JSON).content(body("t", "ANDROID", null)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(DEVICES).header(AUTHORIZATION, bearer("dv-u4")).contentType(MediaType.APPLICATION_JSON)
                        .content(body("t", "SYMBIAN", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"));
        mvc.perform(post(DEVICES).header(AUTHORIZATION, bearer("dv-u4")).contentType(MediaType.APPLICATION_JSON)
                        .content(body(" ", "ANDROID", null)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(DEVICES).header(AUTHORIZATION, bearer("dv-u4")).contentType(MediaType.APPLICATION_JSON)
                        .content(body("t", "ANDROID", "vietnamese")))
                .andExpect(status().isBadRequest());
        mvc.perform(delete(DEVICES + "/t")).andExpect(status().isUnauthorized());
    }
}
