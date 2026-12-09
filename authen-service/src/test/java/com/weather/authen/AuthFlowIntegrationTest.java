package com.weather.authen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.weather.authen.model.User;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Chạy trên MongoDB local (mongodb://localhost:27017). Mỗi lần chạy dùng một database riêng
 * wf_test_auth_&lt;random&gt; và xóa nó sau khi xong.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthFlowIntegrationTest {

    private static final String MONGO_BASE = "mongodb://localhost:27017";
    /** -Dwf.test.authDb=wf_test_auth_x cho phép chạy trên DB đã khởi tạo bằng script mongosh (có validator). */
    private static final String DB_NAME = System.getProperty("wf.test.authDb",
            "wf_test_auth_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));

    @DynamicPropertySource
    static void mongoProps(DynamicPropertyRegistry registry) {
        // DB này bị drop sau khi chạy xong, nên chỉ chấp nhận tên DB thử nghiệm.
        if (!DB_NAME.startsWith("wf_test_")) {
            throw new IllegalArgumentException("wf.test.authDb phải bắt đầu bằng wf_test_: " + DB_NAME);
        }
        registry.add("spring.data.mongodb.uri", () -> MONGO_BASE + "/" + DB_NAME);
    }

    @AfterAll
    static void dropDatabase() {
        if (!DB_NAME.startsWith("wf_test_")) {
            return;
        }
        try (MongoClient client = MongoClients.create(MONGO_BASE)) {
            client.getDatabase(DB_NAME).drop();
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper om;

    @Autowired
    private MongoTemplate mongoTemplate;

    private ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode data(ResultActions actions) throws Exception {
        return om.readTree(actions.andReturn().getResponse().getContentAsString()).get("data");
    }

    @Test
    void registerLoginRefreshMeLogout() throws Exception {
        String register = """
                {"fullName":"Nguyễn Văn A","email":"a@gmail.com","phone":"0987654321",
                 "password":"Passw0rd","confirmPassword":"Passw0rd"}""";
        JsonNode reg = data(postJson("/api/v1/auth/register", register)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.user.email").value("a@gmail.com"))
                .andExpect(jsonPath("$.data.user.phone").value("+84987654321"))
                .andExpect(jsonPath("$.data.user.roles[0]").value("USER")));
        assertThat(reg.get("accessToken").asText()).isNotBlank();

        // Trùng email
        postJson("/api/v1/auth/register", register).andExpect(status().isConflict());

        // Đăng nhập bằng số điện thoại
        JsonNode login = data(postJson("/api/v1/auth/login",
                "{\"identifier\":\"0987 654 321\",\"password\":\"Passw0rd\"}")
                .andExpect(status().isOk()));

        // Sai mật khẩu
        postJson("/api/v1/auth/login", "{\"identifier\":\"a@gmail.com\",\"password\":\"wrong123\"}")
                .andExpect(status().isUnauthorized());

        // /me cần token
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + login.get("accessToken").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Nguyễn Văn A"))
                .andExpect(jsonPath("$.data.hasPassword").value(true));

        // Refresh xoay vòng, dùng lại token cũ bị từ chối
        String oldRefresh = login.get("refreshToken").asText();
        JsonNode refreshed = data(postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + oldRefresh + "\"}")
                .andExpect(status().isOk()));
        assertThat(refreshed.get("refreshToken").asText()).isNotEqualTo(oldRefresh);

        // Tab thứ hai dùng lại token cũ ngay trong thời gian ân hạn (test: 1s) => vẫn được cấp token mới
        JsonNode secondTab = data(postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + oldRefresh + "\"}")
                .andExpect(status().isOk()));
        assertThat(secondTab.get("refreshToken").asText()).isNotEqualTo(refreshed.get("refreshToken").asText());

        // Quá thời gian ân hạn mà token cũ vẫn bị dùng lại => coi là bị đánh cắp, thu hồi toàn bộ phiên
        Thread.sleep(1300);
        postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + oldRefresh + "\"}")
                .andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + refreshed.get("refreshToken").asText() + "\"}")
                .andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + secondTab.get("refreshToken").asText() + "\"}")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void updateProfileAndChangePassword() throws Exception {
        JsonNode reg = data(postJson("/api/v1/auth/register", """
                {"fullName":"Phạm D","email":"d@gmail.com","password":"Passw0rd","confirmPassword":"Passw0rd"}""")
                .andExpect(status().isCreated()));
        String bearer = "Bearer " + reg.get("accessToken").asText();

        mvc.perform(put("/api/v1/auth/me").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Phạm Văn D\",\"phone\":\"0933444555\",\"organization\":\"Viện Khí tượng\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Phạm Văn D"))
                .andExpect(jsonPath("$.data.phone").value("+84933444555"))
                .andExpect(jsonPath("$.data.organization").value("Viện Khí tượng"));

        // Sai mật khẩu hiện tại
        mvc.perform(post("/api/v1/auth/change-password").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"wrong999\",\"newPassword\":\"NewPass123\",\"confirmPassword\":\"NewPass123\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/v1/auth/change-password").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Passw0rd\",\"newPassword\":\"NewPass123\",\"confirmPassword\":\"NewPass123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());

        // Phiên cũ bị thu hồi, mật khẩu cũ hết hiệu lực, mật khẩu mới đăng nhập được
        postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + reg.get("refreshToken").asText() + "\"}")
                .andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/login", "{\"identifier\":\"d@gmail.com\",\"password\":\"Passw0rd\"}")
                .andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/login", "{\"identifier\":\"0933444555\",\"password\":\"NewPass123\"}")
                .andExpect(status().isOk());
    }

    @Test
    void registerValidation() throws Exception {
        postJson("/api/v1/auth/register",
                "{\"fullName\":\"\",\"email\":\"bad\",\"password\":\"short\",\"confirmPassword\":\"x\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.fullName").exists())
                .andExpect(jsonPath("$.errors.password").exists());
    }

    /** Accept-Language: en trả message tiếng Anh (lỗi nghiệp vụ, validation, 401, thành công); mặc định là tiếng Việt. */
    @Test
    void messagesFollowAcceptLanguage() throws Exception {
        String body = """
                {"fullName":"Lang","email":"lang@gmail.com","password":"Passw0rd","confirmPassword":"Passw0rd"}""";
        mvc.perform(post("/api/v1/auth/register").header("Accept-Language", "en-US,en;q=0.9")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("auth.register.success"))
                .andExpect(jsonPath("$.message").value("Registration successful"));

        mvc.perform(post("/api/v1/auth/register").header("Accept-Language", "en")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("auth.email.exists"))
                .andExpect(jsonPath("$.message").value("Email is already in use"));
        postJson("/api/v1/auth/register", body)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("auth.email.exists"))
                .andExpect(jsonPath("$.message").value("Email đã được sử dụng"));

        mvc.perform(post("/api/v1/auth/register").header("Accept-Language", "en")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"\",\"email\":\"bad\",\"password\":\"short1\",\"confirmPassword\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"))
                .andExpect(jsonPath("$.errors.fullName").value("Full name is required"))
                .andExpect(jsonPath("$.errors.email").value("Invalid email"))
                .andExpect(jsonPath("$.errors.password").value("Password must be 8 to 64 characters long"));
        postJson("/api/v1/auth/register",
                "{\"fullName\":\"A\",\"email\":\"x@gmail.com\",\"password\":\"short1\",\"confirmPassword\":\"x\"}")
                .andExpect(jsonPath("$.errors.password").value("Mật khẩu phải từ 8 đến 64 ký tự"));

        // 401 từ security filter chain (entry point) cũng theo Accept-Language; ngôn ngữ không hỗ trợ => vi.
        mvc.perform(get("/api/v1/auth/me").header("Accept-Language", "en"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.unauthorized"))
                .andExpect(jsonPath("$.message").value("You are not signed in or your session has expired"));
        mvc.perform(get("/api/v1/auth/me").header("Accept-Language", "fr"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Bạn chưa đăng nhập hoặc phiên đăng nhập đã hết hạn"));

        mvc.perform(post("/api/v1/auth/otp/send").header("Accept-Language", "en")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"0966111222\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/otp/send").header("Accept-Language", "en")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"0966111222\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("auth.otp.resendTooSoon"))
                .andExpect(jsonPath("$.message", containsString("seconds before requesting a new code")));
    }

    @Test
    void phoneOtpLoginAutoRegisters() throws Exception {
        JsonNode sent = data(postJson("/api/v1/auth/otp/send", "{\"phone\":\"0912345678\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registered").value(false)));
        String otp = sent.get("devOtp").asText();

        // Gửi lại quá nhanh
        postJson("/api/v1/auth/otp/send", "{\"phone\":\"0912345678\"}").andExpect(status().isTooManyRequests());

        String wrong = otp.equals("000000") ? "111111" : "000000";
        postJson("/api/v1/auth/otp/verify", "{\"phone\":\"0912345678\",\"code\":\"" + wrong + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("còn 2 lần")));

        postJson("/api/v1/auth/otp/verify",
                "{\"phone\":\"0912345678\",\"code\":\"" + otp + "\",\"fullName\":\"Trần B\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.phone").value("+84912345678"))
                .andExpect(jsonPath("$.data.user.phoneVerified").value(true))
                .andExpect(jsonPath("$.data.user.fullName").value("Trần B"));

        // Mã đã dùng không dùng lại được
        postJson("/api/v1/auth/otp/verify", "{\"phone\":\"0912345678\",\"code\":\"" + otp + "\"}")
                .andExpect(status().isBadRequest());

        Document user = mongoTemplate.getCollection("users").find(new Document("phone", "+84912345678")).first();
        assertThat(user).isNotNull();
        assertThat(user.getBoolean("phoneVerified")).isTrue();
        assertThat(user.get("lastLoginAt")).isNotNull();
    }

    /** Sau max-attempts lần sai, ngay cả mã đúng cũng bị từ chối. */
    @Test
    void otpLockedAfterMaxAttempts() throws Exception {
        String phone = "0977111222";
        String otp = data(postJson("/api/v1/auth/otp/send", "{\"phone\":\"" + phone + "\"}")
                .andExpect(status().isOk())).get("devOtp").asText();
        String wrong = otp.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 3; i++) {
            postJson("/api/v1/auth/otp/verify", "{\"phone\":\"" + phone + "\",\"code\":\"" + wrong + "\"}")
                    .andExpect(status().isBadRequest());
        }
        postJson("/api/v1/auth/otp/verify", "{\"phone\":\"" + phone + "\",\"code\":\"" + otp + "\"}")
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void passwordLoginLockedAfterRepeatedFailures() throws Exception {
        postJson("/api/v1/auth/register", """
                {"fullName":"Khóa Thử","email":"lock@gmail.com","password":"Passw0rd","confirmPassword":"Passw0rd"}""")
                .andExpect(status().isCreated());
        String wrong = "{\"identifier\":\"lock@gmail.com\",\"password\":\"wrong123\"}";
        String right = "{\"identifier\":\"lock@gmail.com\",\"password\":\"Passw0rd\"}";

        // Sai rồi đúng: bộ đếm về 0, chưa bị khóa
        for (int i = 0; i < 4; i++) {
            postJson("/api/v1/auth/login", wrong).andExpect(status().isUnauthorized());
        }
        postJson("/api/v1/auth/login", right).andExpect(status().isOk());

        // Sai đủ 5 lần liên tiếp: lần thứ 5 bị khóa tạm, kể cả nhập đúng mật khẩu sau đó
        for (int i = 0; i < 4; i++) {
            postJson("/api/v1/auth/login", wrong).andExpect(status().isUnauthorized());
        }
        postJson("/api/v1/auth/login", wrong)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("auth.login.tooManyAttempts"));
        postJson("/api/v1/auth/login", right).andExpect(status().isTooManyRequests());
    }

    @Test
    void otpIsNotExposedByDefault() {
        // Môi trường test bật expose-otp-in-response; giá trị mặc định (production) phải là tắt.
        assertThat(new com.weather.authen.config.AppProperties().getSms().isExposeOtpInResponse()).isFalse();
    }

    @Test
    void providersAndOAuth2Redirect() throws Exception {
        mvc.perform(get("/api/v1/auth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value("google"))
                .andExpect(jsonPath("$.data[0].enabled").value(true))
                .andExpect(jsonPath("$.data[1].id").value("microsoft"))
                .andExpect(jsonPath("$.data[1].enabled").value(false));

        mvc.perform(get("/api/v1/auth/oauth2/authorization/google"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", containsString("accounts.google.com")))
                .andExpect(header().string("Location",
                        containsString("redirect_uri=http://localhost/api/v1/auth/login/oauth2/code/google")));

        mvc.perform(get("/api/v1/auth/oauth2/authorization/microsoft"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", containsString("login.microsoftonline.com")));
    }

    /** Nhiều request đăng ký cùng email/SĐT chạy đồng thời: đúng 1 thành công, còn lại 409 (không phải 500). */
    @Test
    void concurrentDuplicateRegistrationReturnsConflict() throws Exception {
        int threads = 6;
        List<Integer> sameEmail = registerConcurrently(threads, i -> """
                {"fullName":"Race","email":"race@gmail.com","phone":"09110000%02d",
                 "password":"Passw0rd","confirmPassword":"Passw0rd"}""".formatted(i), "Email đã được sử dụng");
        assertThat(sameEmail).containsOnly(201, 409);
        assertThat(sameEmail).filteredOn(s -> s == 201).hasSize(1);

        List<Integer> samePhone = registerConcurrently(threads, i -> """
                {"fullName":"Race","email":"race%d@gmail.com","phone":"0922000111",
                 "password":"Passw0rd","confirmPassword":"Passw0rd"}""".formatted(i), "Số điện thoại đã được sử dụng");
        assertThat(samePhone).containsOnly(201, 409);
        assertThat(samePhone).filteredOn(s -> s == 201).hasSize(1);

        assertThat(mongoTemplate.getCollection("users").countDocuments(new Document("email", "race@gmail.com")))
                .isEqualTo(1);
        assertThat(mongoTemplate.getCollection("users").countDocuments(new Document("phone", "+84922000111")))
                .isEqualTo(1);
    }

    private List<Integer> registerConcurrently(int threads, IntFunction<String> body, String conflictMessage)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String json = body.apply(i);
                Callable<MvcResult> task = () -> {
                    start.await();
                    return postJson("/api/v1/auth/register", json).andReturn();
                };
                futures.add(pool.submit(task));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<MvcResult> f : futures) {
                MvcResult r = f.get();
                int code = r.getResponse().getStatus();
                statuses.add(code);
                if (code == 409) {
                    assertThat(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains(conflictMessage);
                }
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    /** Nhiều request refresh cùng một token đồng thời: chỉ một request được cấp token mới. */
    @Test
    void concurrentRefreshFromSeveralTabsKeepsSession() throws Exception {
        // Nhiều tab cùng làm mới bằng một refresh token: chỉ một request xoay vòng token (findAndModify nguyên tử),
        // các request còn lại rơi vào thời gian ân hạn nên vẫn nhận token mới thay vì bị đăng xuất.
        JsonNode reg = data(postJson("/api/v1/auth/register", """
                {"fullName":"Lê E","email":"e@gmail.com","password":"Passw0rd","confirmPassword":"Passw0rd"}""")
                .andExpect(status().isCreated()));
        String body = "{\"refreshToken\":\"" + reg.get("refreshToken").asText() + "\"}";

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return postJson("/api/v1/auth/refresh", body).andReturn().getResponse();
                }));
            }
            start.countDown();
            List<String> newTokens = new ArrayList<>();
            for (Future<MockHttpServletResponse> f : futures) {
                MockHttpServletResponse res = f.get();
                assertThat(res.getStatus()).isEqualTo(200);
                newTokens.add(om.readTree(res.getContentAsString()).get("data").get("refreshToken").asText());
            }
            assertThat(newTokens).doesNotHaveDuplicates();
            // Các token mới vẫn dùng được (phiên không bị thu hồi)
            for (String t : newTokens) {
                postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + t + "\"}").andExpect(status().isOk());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void indexesExistWithExpectedNames() {
        Map<String, Document> users = indexes("users");
        assertThat(users).containsKeys("ux_users_email", "ux_users_phone", "ix_users_status");
        assertThat(users.get("ux_users_email").getBoolean("unique")).isTrue();
        assertThat(users.get("ux_users_email").get("partialFilterExpression", Document.class))
                .isEqualTo(new Document("email", new Document("$type", "string")));
        assertThat(users.get("ux_users_phone").getBoolean("unique")).isTrue();
        assertThat(users.get("ux_users_phone").get("partialFilterExpression", Document.class))
                .isEqualTo(new Document("phone", new Document("$type", "string")));

        Map<String, Document> social = indexes("social_accounts");
        assertThat(social).containsKeys("ux_social_provider_uid", "ix_social_user");
        assertThat(social.get("ux_social_provider_uid").getBoolean("unique")).isTrue();
        assertThat(social.get("ux_social_provider_uid").get("key", Document.class))
                .isEqualTo(new Document("provider", 1).append("providerUserId", 1));

        Map<String, Document> refresh = indexes("refresh_tokens");
        assertThat(refresh).containsKeys("ux_refresh_token_hash", "ix_refresh_user", "ttl_refresh_expires");
        assertThat(refresh.get("ux_refresh_token_hash").getBoolean("unique")).isTrue();
        assertThat(((Number) refresh.get("ttl_refresh_expires").get("expireAfterSeconds")).longValue()).isZero();

        Map<String, Document> otp = indexes("otp_codes");
        assertThat(otp).containsKeys("ix_otp_phone_created", "ttl_otp_expires");
        assertThat(otp.get("ix_otp_phone_created").get("key", Document.class))
                .isEqualTo(new Document("phone", 1).append("createdAt", -1));
        assertThat(((Number) otp.get("ttl_otp_expires").get("expireAfterSeconds")).longValue()).isEqualTo(3600);
    }

    /** Dữ liệu lưu đúng hợp đồng: roles nhúng, user_credentials._id là string, có lastLoginAt. */
    @Test
    void documentsFollowContract() throws Exception {
        JsonNode reg = data(postJson("/api/v1/auth/register", """
                {"fullName":"Võ F","email":"F@Gmail.com","password":"Passw0rd","confirmPassword":"Passw0rd"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.user.email").value("f@gmail.com")));
        String userId = reg.get("user").get("id").asText();
        assertThat(userId).matches("[0-9a-f]{24}");

        Document user = mongoTemplate.getCollection("users").find(new Document("email", "f@gmail.com")).first();
        assertThat(user).isNotNull();
        assertThat(user.get("_id")).isInstanceOf(ObjectId.class);
        assertThat(user.getList("roles", Document.class)).singleElement().satisfies(r -> {
            assertThat(r.getString("role")).isEqualTo("USER");
            assertThat(r.get("assignedAt")).isNotNull();
        });
        assertThat(user.getString("status")).isEqualTo("ACTIVE");
        assertThat(user.get("lastLoginAt")).isNotNull();

        Document credential = mongoTemplate.getCollection("user_credentials")
                .find(new Document("_id", userId)).first();
        assertThat(credential).isNotNull();
        assertThat(credential.getString("passwordHash")).startsWith("$2");

        Document token = mongoTemplate.getCollection("refresh_tokens").find(new Document("userId", userId)).first();
        assertThat(token).isNotNull();
        assertThat(token.getString("tokenHash")).hasSize(64);
        assertThat(token.getBoolean("revoked")).isFalse();

        // Đăng nhập cập nhật lastLoginAt (không phân biệt hoa thường email)
        Date before = user.getDate("lastLoginAt");
        Thread.sleep(5);
        postJson("/api/v1/auth/login", "{\"identifier\":\"F@gmail.COM\",\"password\":\"Passw0rd\"}")
                .andExpect(status().isOk());
        User reloaded = mongoTemplate.findById(userId, User.class);
        assertThat(reloaded).isNotNull();
        assertThat(reloaded.getLastLoginAt()).isAfter(before.toInstant());
    }

    private Map<String, Document> indexes(String collection) {
        Map<String, Document> result = new HashMap<>();
        for (Document d : mongoTemplate.getCollection(collection).listIndexes()) {
            result.put(d.getString("name"), d);
        }
        return result;
    }
}
