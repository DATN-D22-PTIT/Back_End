package com.weather.authen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * API quản trị (/api/v1/auth/admin/**) và nhật ký audit_logs. Chạy trên MongoDB local, database riêng
 * wf_test_admin_&lt;random&gt; bị xóa sau khi xong. Mỗi test tự tạo người dùng riêng (email / SĐT không trùng).
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminFlowIntegrationTest {

    private static final String MONGO_BASE = "mongodb://localhost:27017";
    /** -Dwf.test.adminDb=wf_test_x cho phép chạy trên DB đã khởi tạo bằng script mongosh (có validator). */
    private static final String DB_NAME = System.getProperty("wf.test.adminDb",
            "wf_test_admin_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
    private static final String ADMIN = "/api/v1/auth/admin";
    private static final String PASSWORD = "Passw0rd";
    private static final AtomicInteger SEQ = new AtomicInteger();

    @DynamicPropertySource
    static void mongoProps(DynamicPropertyRegistry registry) {
        // DB này bị drop sau khi chạy xong, nên chỉ chấp nhận tên DB thử nghiệm.
        if (!DB_NAME.startsWith("wf_test_")) {
            throw new IllegalArgumentException("wf.test.adminDb phải bắt đầu bằng wf_test_: " + DB_NAME);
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

    // ---------- Phân quyền ----------

    @Test
    void adminEndpointsRequireActiveAdmin() throws Exception {
        Account user = register("Người Dùng Thường", null);
        Account admin = admin("Quản Trị A");

        mvc.perform(get(ADMIN + "/stats"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.unauthorized"));
        mvc.perform(get(ADMIN + "/users").header("Authorization", user.bearer()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.forbidden"))
                .andExpect(jsonPath("$.message").value("Bạn không có quyền thực hiện thao tác này"));
        mvc.perform(get(ADMIN + "/stats").header("Authorization", user.bearer()).header("Accept-Language", "en"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("You do not have permission to perform this action"));
        mvc.perform(get(ADMIN + "/audit-logs").header("Authorization", user.bearer()))
                .andExpect(status().isUnauthorized());

        Account researcher = register("Nhà Nghiên Cứu", null);
        setRoles(researcher.id(), "RESEARCHER", "USER");
        mvc.perform(get(ADMIN + "/roles").header("Authorization", login(researcher).bearer()))
                .andExpect(status().isUnauthorized());

        mvc.perform(get(ADMIN + "/stats").header("Authorization", admin.bearer())).andExpect(status().isOk());
        mvc.perform(get(ADMIN + "/users").header("Authorization", admin.bearer())).andExpect(status().isOk());

        // Gỡ ADMIN / khóa trong DB có hiệu lực ngay dù access token cũ vẫn còn vai trò ADMIN.
        setRoles(admin.id(), "USER");
        mvc.perform(get(ADMIN + "/stats").header("Authorization", admin.bearer())).andExpect(status().isUnauthorized());
        setRoles(admin.id(), "ADMIN", "USER");
        mvc.perform(get(ADMIN + "/stats").header("Authorization", admin.bearer())).andExpect(status().isOk());
        mongoTemplate.getCollection("users").updateOne(new Document("_id", new ObjectId(admin.id())),
                new Document("$set", new Document("status", "LOCKED")));
        mvc.perform(get(ADMIN + "/stats").header("Authorization", admin.bearer())).andExpect(status().isUnauthorized());
    }

    // ---------- Khóa / mở khóa ----------

    @Test
    void lockBlocksLoginRefreshAndOtpUntilUnlocked() throws Exception {
        Account admin = admin("Quản Trị Khóa");
        Account target = register("Người Bị Khóa", "0351000001");

        mvc.perform(withJson(put(ADMIN + "/users/" + target.id() + "/status"), admin,
                        "{\"status\":\"LOCKED\",\"reason\":\"Gửi spam\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("admin.user.locked"))
                .andExpect(jsonPath("$.data.status").value("LOCKED"))
                .andExpect(jsonPath("$.data.lockReason").value("Gửi spam"))
                .andExpect(jsonPath("$.data.lockedAt").isNotEmpty());

        // Khóa thu hồi mọi refresh token: làm mới báo rõ "bị khóa" (403), không phải lỗi phiên chung chung.
        postJson("/api/v1/auth/refresh", "{\"refreshToken\":\"" + target.refreshToken() + "\"}")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("auth.account.locked"));
        Document token = mongoTemplate.getCollection("refresh_tokens")
                .find(new Document("userId", target.id())).first();
        assertThat(token).isNotNull();
        assertThat(token.getBoolean("revoked")).isTrue();

        mvc.perform(post("/api/v1/auth/login").header("Accept-Language", "en")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + target.email() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("auth.account.locked"))
                .andExpect(jsonPath("$.message").value("This account has been locked, please contact an administrator"));
        // Sai mật khẩu vẫn chỉ là 401: không lộ trạng thái khóa cho người không biết mật khẩu.
        postJson("/api/v1/auth/login", "{\"identifier\":\"" + target.email() + "\",\"password\":\"Wrong1234\"}")
                .andExpect(status().isUnauthorized());

        String otp = data(postJson("/api/v1/auth/otp/send", "{\"phone\":\"0351000001\"}")
                .andExpect(status().isOk())).get("devOtp").asText();
        postJson("/api/v1/auth/otp/verify", "{\"phone\":\"0351000001\",\"code\":\"" + otp + "\"}")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("auth.account.locked"));

        // Trạng thái không đổi: không ghi thêm nhật ký.
        mvc.perform(withJson(put(ADMIN + "/users/" + target.id() + "/status"), admin, "{\"status\":\"LOCKED\"}"))
                .andExpect(status().isOk());
        assertThat(countAudit("USER_LOCK", target.id())).isEqualTo(1);
        Document lockLog = mongoTemplate.getCollection("audit_logs")
                .find(new Document("action", "USER_LOCK").append("targetId", target.id())).first();
        assertThat(lockLog).isNotNull();
        assertThat(lockLog.getString("userId")).isEqualTo(admin.id());
        assertThat(lockLog.getString("userName")).isEqualTo("Quản Trị Khóa");
        assertThat(lockLog.getString("result")).isEqualTo("SUCCESS");
        assertThat(lockLog.get("before", Document.class).getString("status")).isEqualTo("ACTIVE");
        assertThat(lockLog.get("after", Document.class).getString("reason")).isEqualTo("Gửi spam");

        // Đăng nhập bị chặn được ghi LOGIN FAILURE (mật khẩu và OTP).
        assertThat(mongoTemplate.getCollection("audit_logs").countDocuments(new Document("action", "LOGIN")
                .append("userId", target.id()).append("result", "FAILURE")
                .append("errorCode", "auth.account.locked"))).isEqualTo(2);

        mvc.perform(withJson(put(ADMIN + "/users/" + target.id() + "/status"), admin, "{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("admin.user.unlocked"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.lockReason").doesNotExist());
        assertThat(countAudit("USER_UNLOCK", target.id())).isEqualTo(1);
        postJson("/api/v1/auth/login", "{\"identifier\":\"" + target.email() + "\",\"password\":\"" + PASSWORD + "\"}")
                .andExpect(status().isOk());
        Document user = mongoTemplate.getCollection("users").find(new Document("_id", new ObjectId(target.id())))
                .first();
        assertThat(user).isNotNull();
        assertThat(user).doesNotContainKeys("lockReason", "lockedAt", "lockedBy");
    }

    @Test
    void safetyRulesRejectSelfLockAndSelfDemotion() throws Exception {
        Account admin = admin("Quản Trị Tự Khóa");

        mvc.perform(withJson(put(ADMIN + "/users/" + admin.id() + "/status"), admin, "{\"status\":\"LOCKED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("admin.self.lock"));
        mvc.perform(withJson(put(ADMIN + "/users/" + admin.id() + "/roles"), admin, "{\"roles\":[\"USER\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("admin.self.adminRemoval"));
        // Lần bị từ chối cũng được ghi nhật ký.
        assertThat(mongoTemplate.getCollection("audit_logs").countDocuments(new Document("targetId", admin.id())
                .append("result", "FAILURE").append("errorCode", "admin.self.lock"))).isEqualTo(1);
        assertThat(mongoTemplate.getCollection("audit_logs").countDocuments(new Document("action", "ROLE_CHANGE")
                .append("targetId", admin.id()).append("errorCode", "admin.self.adminRemoval"))).isEqualTo(1);
        // Đổi vai trò khác của chính mình mà vẫn giữ ADMIN thì được.
        mvc.perform(withJson(put(ADMIN + "/users/" + admin.id() + "/roles"), admin,
                        "{\"roles\":[\"ADMIN\",\"RESEARCHER\",\"USER\",\"ADMIN\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("admin.user.rolesUpdated"))
                .andExpect(jsonPath("$.data.roles.length()").value(3));

        mvc.perform(withJson(put(ADMIN + "/users/" + admin.id() + "/roles"), admin, "{\"roles\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.roles").value("Vui lòng chọn ít nhất một vai trò"));
        mvc.perform(withJson(put(ADMIN + "/users/" + admin.id() + "/roles"), admin, "{\"roles\":[\"SUPER\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.body.invalid"));
        mvc.perform(withJson(put(ADMIN + "/users/" + admin.id() + "/status"), admin, "{\"reason\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.status").exists());
        mvc.perform(withJson(put(ADMIN + "/users/" + new ObjectId().toHexString() + "/status"), admin,
                        "{\"status\":\"LOCKED\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("auth.user.notFound"));
        mvc.perform(get(ADMIN + "/users/" + new ObjectId().toHexString()).header("Authorization", admin.bearer()))
                .andExpect(status().isNotFound());
    }

    @Test
    void roleChangeKeepsAssignmentsAndIsAudited() throws Exception {
        Account admin = admin("Quản Trị Vai Trò");
        Account target = register("Người Được Nâng Quyền", null);

        mvc.perform(withJson(put(ADMIN + "/users/" + target.id() + "/roles"), admin,
                        "{\"roles\":[\"USER\",\"RESEARCHER\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles[0]").value("RESEARCHER"))
                .andExpect(jsonPath("$.data.roles[1]").value("USER"));
        Document user = mongoTemplate.getCollection("users").find(new Document("_id", new ObjectId(target.id())))
                .first();
        assertThat(user).isNotNull();
        List<Document> roles = user.getList("roles", Document.class);
        assertThat(roles).hasSize(2);
        assertThat(roles.get(0).getString("role")).isEqualTo("USER");
        assertThat(roles.get(0).get("assignedBy")).isNull();
        assertThat(roles.get(1).getString("role")).isEqualTo("RESEARCHER");
        assertThat(roles.get(1).getString("assignedBy")).isEqualTo(admin.id());

        Document log = mongoTemplate.getCollection("audit_logs")
                .find(new Document("action", "ROLE_CHANGE").append("targetId", target.id())).first();
        assertThat(log).isNotNull();
        assertThat(log.get("before", Document.class).getList("roles", String.class)).containsExactly("USER");
        assertThat(log.get("after", Document.class).getList("roles", String.class))
                .containsExactly("RESEARCHER", "USER");
        assertThat(log.getString("targetName")).isEqualTo("Người Được Nâng Quyền");

        // Vai trò mới có trong access token sau khi đăng nhập lại.
        JsonNode relogin = data(postJson("/api/v1/auth/login",
                "{\"identifier\":\"" + target.email() + "\",\"password\":\"" + PASSWORD + "\"}"));
        assertThat(relogin.get("user").get("roles").toString()).contains("RESEARCHER");
    }

    /**
     * Hai ADMIN cuối cùng khóa / gỡ quyền lẫn nhau cùng lúc: hệ thống vẫn còn ít nhất một ADMIN đang hoạt động
     * (kiểm tra trước khi ghi + kiểm tra lại sau khi ghi và hoàn tác).
     */
    @Test
    void concurrentAdminChangesKeepAtLeastOneActiveAdmin() throws Exception {
        for (int round = 0; round < 4; round++) {
            Account a = admin("ADMIN đua A" + round);
            Account b = admin("ADMIN đua B" + round);
            // Chỉ để lại A và B là ADMIN đang hoạt động.
            mongoTemplate.getCollection("users").updateMany(
                    new Document("roles.role", "ADMIN").append("_id",
                            new Document("$nin", List.of(new ObjectId(a.id()), new ObjectId(b.id())))),
                    new Document("$set", new Document("status", "LOCKED")));
            assertThat(activeAdmins()).isEqualTo(2);

            boolean viaRoles = round % 2 == 1;
            List<Integer> statuses = race(
                    viaRoles ? withJson(put(ADMIN + "/users/" + b.id() + "/roles"), a, "{\"roles\":[\"USER\"]}")
                            : withJson(put(ADMIN + "/users/" + b.id() + "/status"), a, "{\"status\":\"LOCKED\"}"),
                    viaRoles ? withJson(put(ADMIN + "/users/" + a.id() + "/roles"), b, "{\"roles\":[\"USER\"]}")
                            : withJson(put(ADMIN + "/users/" + a.id() + "/status"), b, "{\"status\":\"LOCKED\"}"));

            assertThat(statuses).allMatch(s -> s == 200 || s == 403 || s == 409);
            assertThat(activeAdmins()).isGreaterThanOrEqualTo(1);
        }
    }

    // ---------- Tạo người dùng ----------

    @Test
    void createUserValidatesAndAudits() throws Exception {
        Account admin = admin("Quản Trị Tạo");
        String email = "created" + SEQ.incrementAndGet() + "@example.com";

        mvc.perform(withJson(post(ADMIN + "/users"), admin,
                        "{\"fullName\":\"Không Định Danh\",\"roles\":[\"USER\"],\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("admin.user.identifierRequired"));
        mvc.perform(withJson(post(ADMIN + "/users"), admin,
                        "{\"fullName\":\"Yếu\",\"email\":\"weak@example.com\",\"roles\":[],\"password\":\"abcdefgh\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"))
                .andExpect(jsonPath("$.errors.password").value("Mật khẩu phải chứa cả chữ và số"))
                .andExpect(jsonPath("$.errors.roles").exists());
        mvc.perform(withJson(post(ADMIN + "/users"), admin,
                        "{\"fullName\":\"Trùng\",\"email\":\"" + admin.email().toUpperCase()
                                + "\",\"roles\":[\"USER\"],\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("auth.email.exists"));

        JsonNode created = data(mvc.perform(withJson(post(ADMIN + "/users"), admin,
                        "{\"fullName\":\"Nhà Khoa Học Mới\",\"email\":\"" + email.toUpperCase()
                                + "\",\"phone\":\"0352000001\",\"organization\":\"Viện KTTV\","
                                + "\"roles\":[\"RESEARCHER\",\"USER\"],\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("admin.user.created"))
                .andExpect(jsonPath("$.data.email").value(email))
                .andExpect(jsonPath("$.data.phone").value("+84352000001"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.providers.length()").value(0))
                .andExpect(jsonPath("$.data.lastLoginAt").doesNotExist()));
        assertThat(created.get("roles").toString()).isEqualTo("[\"RESEARCHER\",\"USER\"]");

        JsonNode login = data(postJson("/api/v1/auth/login",
                "{\"identifier\":\"0352000001\",\"password\":\"" + PASSWORD + "\"}").andExpect(status().isOk()));
        assertThat(login.get("user").get("roles").toString()).contains("RESEARCHER");

        mvc.perform(withJson(post(ADMIN + "/users"), admin,
                        "{\"fullName\":\"Chỉ Có SĐT\",\"phone\":\"0352000002\",\"roles\":[\"USER\"],"
                                + "\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.email").doesNotExist());
        mvc.perform(withJson(post(ADMIN + "/users"), admin,
                        "{\"fullName\":\"Trùng SĐT\",\"phone\":\"+84352000002\",\"roles\":[\"USER\"],"
                                + "\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("auth.phone.exists"));

        Document log = mongoTemplate.getCollection("audit_logs")
                .find(new Document("action", "USER_CREATE").append("targetId", created.get("id").asText())).first();
        assertThat(log).isNotNull();
        assertThat(log.getString("userId")).isEqualTo(admin.id());
        assertThat(log.get("after", Document.class).getString("email")).isEqualTo(email);
    }

    // ---------- Danh sách / thống kê / vai trò ----------

    @Test
    void listUsersSearchesFiltersSortsAndPaginates() throws Exception {
        Account admin = admin("Quản Trị Danh Sách");
        String tag = "Zeta" + SEQ.incrementAndGet();
        Account nguyen = register("Nguyễn Thị " + tag, "0353000001");
        Account tran = register("Trần Văn " + tag, null);
        Account le = register("Lê Đức " + tag, null);
        setRoles(tran.id(), "RESEARCHER", "USER");
        mongoTemplate.getCollection("users").updateOne(new Document("_id", new ObjectId(le.id())),
                new Document("$set", new Document("status", "LOCKED")));
        mongoTemplate.getCollection("social_accounts").insertOne(new Document("userId", nguyen.id())
                .append("provider", "GOOGLE").append("providerUserId", "g-" + tag).append("createdAt", new Date()));

        JsonNode all = list(admin, "q=" + tag.toLowerCase());
        assertThat(all.get("total").asLong()).isEqualTo(3);
        assertThat(all.get("page").asInt()).isZero();
        assertThat(all.get("size").asInt()).isEqualTo(20);

        // Không phân biệt dấu / hoa thường: "nguyen thi" khớp "Nguyễn Thị", "duc" khớp "Đức".
        JsonNode accent = list(admin, "q=nguyen thi " + tag);
        assertThat(accent.get("total").asLong()).isEqualTo(1);
        JsonNode item = accent.get("items").get(0);
        assertThat(item.get("id").asText()).isEqualTo(nguyen.id());
        assertThat(item.get("providers").toString()).isEqualTo("[\"GOOGLE\"]");
        for (String field : List.of("fullName", "email", "phone", "roles", "status", "emailVerified",
                "phoneVerified", "providers", "lastLoginAt", "createdAt")) {
            assertThat(item.has(field)).as(field).isTrue();
        }
        assertThat(list(admin, "q=DUC " + tag).get("total").asLong()).isEqualTo(1);
        // SĐT: nhập 0353 000 001 khớp +84353000001; email theo một phần.
        assertThat(list(admin, "q=0353 000 001").get("items").get(0).get("id").asText()).isEqualTo(nguyen.id());
        assertThat(list(admin, "q=" + tran.email().substring(0, tran.email().indexOf('@'))).get("total").asLong())
                .isEqualTo(1);
        assertThat(list(admin, "q=" + le.id()).get("items").get(0).get("id").asText()).isEqualTo(le.id());

        assertThat(list(admin, "q=" + tag + "&role=RESEARCHER").get("items").get(0).get("id").asText())
                .isEqualTo(tran.id());
        JsonNode locked = list(admin, "q=" + tag + "&status=LOCKED");
        assertThat(locked.get("total").asLong()).isEqualTo(1);
        assertThat(locked.get("items").get(0).get("status").asText()).isEqualTo("LOCKED");

        JsonNode byName = list(admin, "q=" + tag + "&sort=fullName,asc");
        assertThat(names(byName)).containsExactly("Lê Đức " + tag, "Nguyễn Thị " + tag, "Trần Văn " + tag);
        JsonNode newest = list(admin, "q=" + tag);
        assertThat(newest.get("items").get(0).get("id").asText()).isEqualTo(le.id());

        JsonNode page0 = list(admin, "q=" + tag + "&size=2&page=0&sort=fullName,desc");
        JsonNode page1 = list(admin, "q=" + tag + "&size=2&page=1&sort=fullName,desc");
        assertThat(page0.get("items").size()).isEqualTo(2);
        assertThat(page1.get("items").size()).isEqualTo(1);
        assertThat(page1.get("total").asLong()).isEqualTo(3);
        assertThat(names(page1)).containsExactly("Lê Đức " + tag);
        assertThat(list(admin, "size=1000").get("size").asInt()).isEqualTo(100);

        mvc.perform(get(ADMIN + "/users?sort=password,asc").header("Authorization", admin.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("admin.sort.invalid"));
        mvc.perform(get(ADMIN + "/users?role=GOD").header("Authorization", admin.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.param.invalid"));

        mvc.perform(get(ADMIN + "/users/" + nguyen.id()).header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Nguyễn Thị " + tag))
                .andExpect(jsonPath("$.data.providers[0]").value("GOOGLE"));
    }

    @Test
    void statsMatchDatabase() throws Exception {
        Account admin = admin("Quản Trị Thống Kê");
        // Người dùng cũ: tạo 30 ngày trước, đăng nhập 3 ngày trước -> không tính vào newLast7Days / activeLast24h.
        Instant old = Instant.now().minus(30, ChronoUnit.DAYS);
        mongoTemplate.getCollection("users").insertOne(new Document("fullName", "Người Dùng Cũ")
                .append("email", "old" + SEQ.incrementAndGet() + "@example.com")
                .append("status", "ACTIVE")
                .append("roles", List.of(new Document("role", "USER").append("assignedAt", Date.from(old))))
                .append("createdAt", Date.from(old))
                .append("lastLoginAt", Date.from(Instant.now().minus(3, ChronoUnit.DAYS))));

        JsonNode stats = data(mvc.perform(get(ADMIN + "/stats").header("Authorization", admin.bearer()))
                .andExpect(status().isOk()));
        var users = mongoTemplate.getCollection("users");
        assertThat(stats.get("total").asLong()).isEqualTo(users.countDocuments());
        for (String role : List.of("USER", "RESEARCHER", "ADMIN")) {
            assertThat(stats.get("byRole").get(role).asLong()).as(role)
                    .isEqualTo(users.countDocuments(new Document("roles.role", role)));
        }
        for (String status : List.of("ACTIVE", "LOCKED")) {
            assertThat(stats.get("byStatus").get(status).asLong()).as(status)
                    .isEqualTo(users.countDocuments(new Document("status", status)));
        }
        Date weekAgo = Date.from(Instant.now().minus(7, ChronoUnit.DAYS));
        Date dayAgo = Date.from(Instant.now().minus(24, ChronoUnit.HOURS));
        assertThat(stats.get("newLast7Days").asLong())
                .isEqualTo(users.countDocuments(new Document("createdAt", new Document("$gte", weekAgo))))
                .isLessThan(stats.get("total").asLong());
        assertThat(stats.get("activeLast24h").asLong())
                .isEqualTo(users.countDocuments(new Document("lastLoginAt", new Document("$gte", dayAgo))))
                .isPositive();
    }

    @Test
    void rolesReturnCountsAndPermissionMatrix() throws Exception {
        Account admin = admin("Quản Trị Quyền");
        JsonNode roles = data(mvc.perform(get(ADMIN + "/roles").header("Authorization", admin.bearer()))
                .andExpect(status().isOk()));

        Map<String, JsonNode> byRole = new HashMap<>();
        roles.get("roles").forEach(r -> byRole.put(r.get("role").asText(), r));
        assertThat(byRole).containsOnlyKeys("USER", "RESEARCHER", "ADMIN");
        assertThat(byRole.get("ADMIN").get("userCount").asLong())
                .isEqualTo(mongoTemplate.getCollection("users").countDocuments(new Document("roles.role", "ADMIN")));
        assertThat(byRole.get("ADMIN").get("permissions").toString()).contains("user.manage", "audit.all", "sim.run");
        assertThat(byRole.get("RESEARCHER").get("permissions").toString()).contains("sim.run", "data.export")
                .doesNotContain("user.manage", "model.manage");
        assertThat(byRole.get("USER").get("permissions").toString()).contains("map.view", "favorite.manage")
                .doesNotContain("sim.run");

        Map<String, JsonNode> catalog = new HashMap<>();
        roles.get("permissions").forEach(p -> catalog.put(p.get("key").asText(), p));
        assertThat(catalog.get("map.view").get("guest").asBoolean()).isTrue();
        assertThat(catalog.get("map.view").get("group").asText()).isEqualTo("mapForecast");
        assertThat(catalog.get("user.manage").get("guest").asBoolean()).isFalse();
        assertThat(catalog.get("user.manage").get("group").asText()).isEqualTo("admin");
    }

    // ---------- Nhật ký ----------

    @Test
    void auditLogsRecordAuthEventsWithClientInfo() throws Exception {
        Account admin = admin("Quản Trị Nhật Ký");
        Account user = register("Người Được Ghi", "0354000001");

        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Forwarded-For", "203.0.113.7, 10.0.0.1")
                        .header("User-Agent", "JUnit-Agent/1.0")
                        .content("{\"identifier\":\"" + user.email() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
        postJson("/api/v1/auth/login", "{\"identifier\":\"" + user.email() + "\",\"password\":\"Wrong1234\"}")
                .andExpect(status().isUnauthorized());
        String ghost = "ghost" + SEQ.incrementAndGet() + "@example.com";
        postJson("/api/v1/auth/login", "{\"identifier\":\"" + ghost + "\",\"password\":\"Wrong1234\"}")
                .andExpect(status().isUnauthorized());
        String otp = data(postJson("/api/v1/auth/otp/send", "{\"phone\":\"0354000001\"}")).get("devOtp").asText();
        String wrongOtp = otp.equals("000000") ? "111111" : "000000";
        postJson("/api/v1/auth/otp/verify", "{\"phone\":\"0354000001\",\"code\":\"" + wrongOtp + "\"}")
                .andExpect(status().isBadRequest());
        mvc.perform(withJson(put("/api/v1/auth/me"), user, "{\"fullName\":\"Người Được Ghi 2\"}"))
                .andExpect(status().isOk());
        mvc.perform(withJson(post("/api/v1/auth/change-password"), user,
                        "{\"currentPassword\":\"Bad12345\",\"newPassword\":\"NewPass123\",\"confirmPassword\":\"NewPass123\"}"))
                .andExpect(status().isBadRequest());
        JsonNode changed = data(mvc.perform(withJson(post("/api/v1/auth/change-password"), user,
                        "{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"NewPass123\",\"confirmPassword\":\"NewPass123\"}"))
                .andExpect(status().isOk()));
        postJson("/api/v1/auth/logout", "{\"refreshToken\":\"" + changed.get("refreshToken").asText() + "\"}")
                .andExpect(status().isOk());

        var logs = mongoTemplate.getCollection("audit_logs");
        assertThat(logs.countDocuments(new Document("action", "REGISTER").append("userId", user.id())))
                .isEqualTo(1);
        Document success = logs.find(new Document("action", "LOGIN").append("userId", user.id())
                .append("result", "SUCCESS").append("ipAddress", "203.0.113.7")).first();
        assertThat(success).isNotNull();
        assertThat(success.getString("userAgent")).isEqualTo("JUnit-Agent/1.0");
        assertThat(success.getString("userName")).isEqualTo("Người Được Ghi");
        assertThat(success.get("after", Document.class).getString("method")).isEqualTo("PASSWORD");
        assertThat(success.get("createdAt")).isInstanceOf(Date.class);

        Document wrongPassword = logs.find(new Document("action", "LOGIN").append("userId", user.id())
                .append("result", "FAILURE").append("errorCode", "auth.credentials.invalid")).first();
        assertThat(wrongPassword).isNotNull();
        Document unknown = logs.find(new Document("action", "LOGIN").append("userName", ghost)).first();
        assertThat(unknown).isNotNull();
        assertThat(unknown.get("userId")).isNull();
        assertThat(unknown.getString("result")).isEqualTo("FAILURE");
        assertThat(unknown.get("after", Document.class).getString("identifier")).isEqualTo(ghost);
        Document otpFailure = logs.find(new Document("action", "LOGIN").append("userId", user.id())
                .append("errorCode", "auth.otp.wrong")).first();
        assertThat(otpFailure).isNotNull();
        assertThat(otpFailure.get("after", Document.class).getString("method")).isEqualTo("OTP");
        assertThat(logs.countDocuments(new Document("action", "PROFILE_UPDATE").append("userId", user.id())))
                .isEqualTo(1);
        assertThat(logs.countDocuments(new Document("action", "PASSWORD_CHANGE").append("userId", user.id())
                .append("result", "FAILURE"))).isEqualTo(1);
        assertThat(logs.countDocuments(new Document("action", "PASSWORD_CHANGE").append("userId", user.id())
                .append("result", "SUCCESS"))).isEqualTo(1);
        assertThat(logs.countDocuments(new Document("action", "LOGOUT").append("userId", user.id()))).isEqualTo(1);

        // API tra cứu: lọc theo hành động / kết quả / người dùng, tìm theo tên, khoảng thời gian.
        JsonNode failures = audit(admin, "action=LOGIN&result=FAILURE&userId=" + user.id());
        assertThat(failures.get("total").asLong()).isEqualTo(2);
        JsonNode first = failures.get("items").get(0);
        for (String field : List.of("id", "userId", "userName", "action", "targetEntity", "targetId", "result",
                "errorCode", "after", "ipAddress", "userAgent", "createdAt")) {
            assertThat(first.has(field)).as(field).isTrue();
        }
        assertThat(first.get("errorCode").asText()).isEqualTo("auth.otp.wrong");
        assertThat(audit(admin, "q=" + ghost).get("total").asLong()).isEqualTo(1);
        assertThat(audit(admin, "q=nguoi duoc ghi 2&action=PASSWORD_CHANGE").get("total").asLong()).isEqualTo(2);
        assertThat(audit(admin, "q=203.0.113").get("total").asLong()).isEqualTo(1);

        String today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).toString();
        String yesterday = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1).toString();
        assertThat(audit(admin, "userId=" + user.id() + "&from=" + today).get("total").asLong()).isGreaterThan(5);
        assertThat(audit(admin, "userId=" + user.id() + "&to=" + yesterday).get("total").asLong()).isZero();
        assertThat(audit(admin, "userId=" + user.id() + "&from=" + Instant.now().plusSeconds(60)).get("total")
                .asLong()).isZero();
        JsonNode paged = audit(admin, "userId=" + user.id() + "&size=2&page=1");
        assertThat(paged.get("items").size()).isEqualTo(2);
        assertThat(paged.get("page").asInt()).isEqualTo(1);

        mvc.perform(get(ADMIN + "/audit-logs?from=" + today + "&to=" + yesterday)
                        .header("Authorization", admin.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("admin.date.range"));
        mvc.perform(get(ADMIN + "/audit-logs?from=hôm-qua").header("Authorization", admin.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("admin.date.invalid"));
        mvc.perform(get(ADMIN + "/audit-logs?action=HACK").header("Authorization", admin.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.param.invalid"));
    }

    /** UC6.6: GET /api/v1/auth/me/audit-logs chỉ trả nhật ký do chính người gọi thực hiện, lọc theo action / thời gian. */
    @Test
    void myAuditLogsReturnOnlyOwnEntries() throws Exception {
        Account me = register("Người Xem Lịch Sử", null);
        Account other = register("Người Khác", null);
        mvc.perform(withJson(put("/api/v1/auth/me"), me, "{\"fullName\":\"Người Xem Lịch Sử 2\"}"))
                .andExpect(status().isOk());
        mvc.perform(withJson(put("/api/v1/auth/me"), other, "{\"fullName\":\"Người Khác 2\"}"))
                .andExpect(status().isOk());
        postJson("/api/v1/auth/login", "{\"identifier\":\"" + me.email() + "\",\"password\":\"Wrong1234\"}")
                .andExpect(status().isUnauthorized());
        long ownTotal = mongoTemplate.getCollection("audit_logs").countDocuments(new Document("userId", me.id()));
        assertThat(ownTotal).isGreaterThanOrEqualTo(3);

        JsonNode all = myAudit(me, "");
        assertThat(all.get("total").asLong()).isEqualTo(ownTotal);
        all.get("items").forEach(i -> assertThat(i.get("userId").asText()).isEqualTo(me.id()));
        // Mới nhất trước: lần đăng nhập sai là thao tác cuối cùng.
        assertThat(all.get("items").get(0).get("action").asText()).isEqualTo("LOGIN");
        assertThat(all.get("items").get(0).get("result").asText()).isEqualTo("FAILURE");
        for (String field : List.of("id", "action", "result", "createdAt")) {
            assertThat(all.get("items").get(0).has(field)).as(field).isTrue();
        }

        JsonNode profile = myAudit(me, "action=PROFILE_UPDATE");
        assertThat(profile.get("total").asLong()).isEqualTo(1);
        assertThat(profile.get("items").get(0).get("after").get("fullName").asText()).isEqualTo("Người Xem Lịch Sử 2");
        // Tham số userId / q của trang quản trị bị bỏ qua: không xem được nhật ký người khác.
        assertThat(myAudit(me, "userId=" + other.id()).get("total").asLong()).isEqualTo(ownTotal);
        String yesterday = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1).toString();
        assertThat(myAudit(me, "to=" + yesterday).get("total").asLong()).isZero();
        JsonNode paged = myAudit(me, "size=1&page=1");
        assertThat(paged.get("items").size()).isEqualTo(1);
        assertThat(paged.get("page").asInt()).isEqualTo(1);
        assertThat(paged.get("size").asInt()).isEqualTo(1);

        mvc.perform(get("/api/v1/auth/me/audit-logs"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.unauthorized"));
        mvc.perform(get("/api/v1/auth/me/audit-logs?action=HACK").header("Authorization", me.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.param.invalid"));
        mvc.perform(get("/api/v1/auth/me/audit-logs?from=hôm-qua").header("Authorization", me.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("admin.date.invalid"));
    }

    /** Không ghi được nhật ký (vd. validator từ chối mọi document) thì đăng nhập vẫn thành công. */
    @Test
    void auditFailureNeverBreaksBusinessFlow() throws Exception {
        Account user = register("Người Đăng Nhập Khi Lỗi Nhật Ký", null);
        long before = mongoTemplate.getCollection("audit_logs").countDocuments();
        mongoTemplate.getDb().runCommand(new Document("collMod", "audit_logs")
                .append("validator", new Document("$jsonSchema", new Document("bsonType", "object")
                        .append("required", List.of("khong_bao_gio_co"))))
                .append("validationLevel", "strict").append("validationAction", "error"));
        try {
            postJson("/api/v1/auth/login",
                    "{\"identifier\":\"" + user.email() + "\",\"password\":\"" + PASSWORD + "\"}")
                    .andExpect(status().isOk());
            postJson("/api/v1/auth/login", "{\"identifier\":\"" + user.email() + "\",\"password\":\"Wrong1234\"}")
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("auth.credentials.invalid"));
            assertThat(mongoTemplate.getCollection("audit_logs").countDocuments()).isEqualTo(before);
        } finally {
            mongoTemplate.getDb().runCommand(new Document("collMod", "audit_logs")
                    .append("validator", new Document()).append("validationLevel", "off"));
        }
    }

    @Test
    void auditIndexesExistWithRetentionTtl() {
        Map<String, Document> audit = new HashMap<>();
        for (Document d : mongoTemplate.getCollection("audit_logs").listIndexes()) {
            audit.put(d.getString("name"), d);
        }
        assertThat(audit).containsKeys("ix_audit_user_time", "ix_audit_action_time", "ix_audit_target",
                "ttl_audit_created");
        assertThat(((Number) audit.get("ttl_audit_created").get("expireAfterSeconds")).longValue())
                .isEqualTo(180L * 24 * 3600);
        assertThat(audit.get("ix_audit_user_time").get("key", Document.class))
                .isEqualTo(new Document("userId", 1).append("createdAt", -1));

        Map<String, Document> users = new HashMap<>();
        for (Document d : mongoTemplate.getCollection("users").listIndexes()) {
            users.put(d.getString("name"), d);
        }
        assertThat(users).containsKeys("ix_users_roles", "ix_users_created");
    }

    // ---------- Hỗ trợ ----------

    /** Tài khoản thử: id, email, access token (dạng "Bearer ..."), refresh token. */
    private record Account(String id, String email, String bearer, String refreshToken) {
    }

    private Account register(String fullName, String phone) throws Exception {
        String email = "u" + SEQ.incrementAndGet() + "." + System.nanoTime() % 100000 + "@example.com";
        String body = "{\"fullName\":\"" + fullName + "\",\"email\":\"" + email + "\","
                + (phone != null ? "\"phone\":\"" + phone + "\"," : "")
                + "\"password\":\"" + PASSWORD + "\",\"confirmPassword\":\"" + PASSWORD + "\"}";
        JsonNode reg = data(postJson("/api/v1/auth/register", body).andExpect(status().isCreated()));
        return new Account(reg.get("user").get("id").asText(), email,
                "Bearer " + reg.get("accessToken").asText(), reg.get("refreshToken").asText());
    }

    /** Đăng ký rồi gán ADMIN trực tiếp trong DB, đăng nhập lại để access token có vai trò ADMIN. */
    private Account admin(String fullName) throws Exception {
        Account account = register(fullName, null);
        setRoles(account.id(), "ADMIN", "USER");
        return login(account);
    }

    private Account login(Account account) throws Exception {
        JsonNode auth = data(postJson("/api/v1/auth/login",
                "{\"identifier\":\"" + account.email() + "\",\"password\":\"" + PASSWORD + "\"}")
                .andExpect(status().isOk()));
        return new Account(account.id(), account.email(), "Bearer " + auth.get("accessToken").asText(),
                auth.get("refreshToken").asText());
    }

    private void setRoles(String userId, String... roles) {
        List<Document> docs = new ArrayList<>();
        for (String r : roles) {
            docs.add(new Document("role", r).append("assignedAt", new Date()));
        }
        mongoTemplate.getCollection("users").updateOne(new Document("_id", new ObjectId(userId)),
                new Document("$set", new Document("roles", docs).append("status", "ACTIVE")));
    }

    private long activeAdmins() {
        return mongoTemplate.getCollection("users")
                .countDocuments(new Document("roles.role", "ADMIN").append("status", "ACTIVE"));
    }

    private long countAudit(String action, String targetId) {
        return mongoTemplate.getCollection("audit_logs")
                .countDocuments(new Document("action", action).append("targetId", targetId));
    }

    private JsonNode list(Account admin, String query) throws Exception {
        return data(mvc.perform(get(ADMIN + "/users?" + query).header("Authorization", admin.bearer()))
                .andExpect(status().isOk()));
    }

    private JsonNode audit(Account admin, String query) throws Exception {
        return data(mvc.perform(get(ADMIN + "/audit-logs?" + query).header("Authorization", admin.bearer()))
                .andExpect(status().isOk()));
    }

    private JsonNode myAudit(Account account, String query) throws Exception {
        return data(mvc.perform(get("/api/v1/auth/me/audit-logs?" + query).header("Authorization", account.bearer()))
                .andExpect(status().isOk()));
    }

    private static List<String> names(JsonNode page) {
        List<String> names = new ArrayList<>();
        page.get("items").forEach(i -> names.add(i.get("fullName").asText()));
        return names;
    }

    /** Gửi hai request cùng lúc, trả mã HTTP của từng request. */
    private List<Integer> race(MockHttpServletRequestBuilder first, MockHttpServletRequestBuilder second)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (MockHttpServletRequestBuilder request : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return mvc.perform(request).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) {
                statuses.add(f.get());
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder builder, Account account,
                                                   String body) {
        return builder.header("Authorization", account.bearer()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode data(ResultActions actions) throws Exception {
        // MockMvc mặc định đọc body theo ISO-8859-1: đọc UTF-8 để so sánh được tên tiếng Việt.
        return om.readTree(actions.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).get("data");
    }
}
