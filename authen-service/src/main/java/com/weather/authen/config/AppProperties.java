package com.weather.authen.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    /** URL gốc của frontend, dùng để redirect sau khi đăng nhập SSO. */
    private String frontendUrl = "http://localhost:5173";

    /** Đường dẫn trang FE nhận token sau khi đăng nhập OAuth2. */
    private String oauth2RedirectPath = "/oauth2/callback";

    private Otp otp = new Otp();
    private Sms sms = new Sms();

    @Data
    public static class Otp {
        private int length = 6;
        /** Thời gian hiệu lực của OTP (giây). */
        private long ttlSeconds = 300;
        /** Khoảng thời gian tối thiểu giữa 2 lần gửi OTP cho cùng 1 SĐT (giây). */
        private long resendIntervalSeconds = 60;
        private int maxAttempts = 5;
    }

    @Data
    public static class Sms {
        /** console | twilio */
        private String provider = "console";
        /** Trả OTP trong response để test khi chạy provider console. Tắt ở môi trường thật. */
        private boolean exposeOtpInResponse = true;
        private Twilio twilio = new Twilio();
    }

    @Data
    public static class Twilio {
        private String accountSid;
        private String authToken;
        private String fromNumber;
    }
}
