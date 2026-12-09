package com.weather.authen.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    /** URL gốc của frontend, dùng để redirect sau khi đăng nhập SSO. */
    private String frontendUrl = "http://localhost:5173";

    /** Đường dẫn trang FE nhận token sau khi đăng nhập OAuth2. */
    private String oauth2RedirectPath = "/oauth2/callback";

    private Auth auth = new Auth();
    private Otp otp = new Otp();
    private Login login = new Login();
    private Sms sms = new Sms();
    private Admin admin = new Admin();
    private Audit audit = new Audit();
    private GoogleIdToken googleIdToken = new GoogleIdToken();

    /**
     * Đăng nhập Google từ app mobile (POST /api/v1/auth/oauth2/google/token): kiểm tra ID token do Google ký
     * (client/GoogleIdTokenClient).
     */
    @Data
    public static class GoogleIdToken {
        /**
         * Client ID được chấp nhận làm "aud" của ID token: client Web (app Android đặt làm serverClientId) và client iOS /
         * Android nếu có. Để trống thì dùng client-id Web của spring.security.oauth2.client.registration.google (khi đã cấu
         * hình thật); vẫn trống thì endpoint trả 503 auth.google.notConfigured.
         */
        private List<String> allowedAudiences = new ArrayList<>();
        /** Khóa công khai của Google (JWK Set); NimbusJwtDecoder tự cache. */
        private String jwkSetUri = "https://www.googleapis.com/oauth2/v3/certs";
        /** Giá trị "iss" hợp lệ của Google ID token. */
        private List<String> issuers = new ArrayList<>(List.of("https://accounts.google.com", "accounts.google.com"));
        /** Sai lệch đồng hồ cho phép khi kiểm tra exp / iat. */
        private Duration clockSkew = Duration.ofSeconds(60);
        /** Thời gian chờ khi tải JWK Set của Google. */
        private Duration connectTimeout = Duration.ofSeconds(3);
        private Duration readTimeout = Duration.ofSeconds(5);
    }

    /** Trang quản trị (/api/v1/auth/admin/**). */
    @Data
    public static class Admin {
        /** Số dòng mỗi trang khi không truyền size. */
        private int defaultPageSize = 20;
        /** size lớn hơn giá trị này thì dùng giá trị này. */
        private int maxPageSize = 100;
        /** Độ dài tối đa của ô tìm kiếm q (dài hơn thì cắt). */
        private int maxQueryLength = 100;
        /** Cửa sổ của số liệu "người dùng mới" (stats.newLast7Days). */
        private Duration newUsersWindow = Duration.ofDays(7);
        /** Cửa sổ của số liệu "đăng nhập gần đây" (stats.activeLast24h). */
        private Duration activeUsersWindow = Duration.ofHours(24);
        /** Độ dài tối đa của lý do khóa tài khoản. */
        private int maxLockReasonLength = 500;
    }

    /** Nhật ký thao tác (audit_logs). */
    @Data
    public static class Audit {
        /** Thời gian giữ nhật ký: TTL index ttl_audit_created (MongoIndexInitializer chỉnh lại TTL khi đổi giá trị). */
        private Duration retention = Duration.ofDays(180);
        /** User-Agent dài hơn thì cắt. */
        private int maxUserAgentLength = 512;
    }

    @Data
    public static class Auth {
        /**
         * Nhiều tab cùng làm mới bằng một refresh token gần như đồng thời: token vừa xoay vòng trong khoảng này
         * được coi là hợp lệ (cấp cặp token mới) thay vì bị xem là token bị đánh cắp.
         */
        private Duration refreshRotationGrace = Duration.ofSeconds(10);
        /** Hệ số chi phí BCrypt khi băm mật khẩu và mã OTP (4..31, tăng 1 thì thời gian băm gấp đôi). */
        private int bcryptStrength = 12;
    }

    @Data
    public static class Otp {
        private int length = 6;
        /** Thời gian hiệu lực của OTP (giây). */
        private long ttlSeconds = 300;
        /** Khoảng thời gian tối thiểu giữa 2 lần gửi OTP cho cùng 1 SĐT (giây). */
        private long resendIntervalSeconds = 60;
        private int maxAttempts = 5;
    }

    /** Chống dò mật khẩu: khóa tạm đăng nhập bằng mật khẩu sau nhiều lần sai liên tiếp. */
    @Data
    public static class Login {
        /** Số lần sai liên tiếp trước khi khóa tạm. */
        private int maxFailedAttempts = 5;
        /** Thời gian khóa tạm (giây). */
        private long lockSeconds = 900;
    }

    @Data
    public static class Sms {
        /** console | twilio */
        private String provider = "console";
        /**
         * Trả OTP trong response (chỉ khi provider console) để thử trên máy dev. Mặc định tắt: bật nhầm ở môi trường thật thì
         * ai cũng đăng nhập được bằng SĐT của người khác. Bật bằng SMS_EXPOSE_OTP=true (chỉ máy dev).
         */
        private boolean exposeOtpInResponse = false;
        private Twilio twilio = new Twilio();
    }

    @Data
    public static class Twilio {
        /** URL gốc của Twilio REST API (gồm phiên bản API). */
        private String baseUrl = "https://api.twilio.com/2010-04-01";
        private String accountSid;
        private String authToken;
        private String fromNumber;
    }
}
