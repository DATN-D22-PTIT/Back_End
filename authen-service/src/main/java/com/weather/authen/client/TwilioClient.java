package com.weather.authen.client;

import com.weather.authen.config.AppProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Twilio Messages API: POST /Accounts/{sid}/Messages.json (form-urlencoded, Basic auth account-sid / auth-token).
 * Bật bằng app.sms.provider=twilio và khai báo account-sid / auth-token / from-number.
 */
@Component
@ConditionalOnProperty(prefix = "app.sms", name = "provider", havingValue = "twilio")
public class TwilioClient {

    private final RestClient http;
    private final AppProperties.Twilio props;

    public TwilioClient(@Qualifier("twilioRestClient") RestClient http, AppProperties appProperties) {
        this.http = http;
        this.props = appProperties.getSms().getTwilio();
    }

    /**
     * Gửi một SMS từ from-number đã cấu hình.
     *
     * @param to số điện thoại nhận, dạng E.164 (+84...)
     * @throws RestClientException khi không gọi được Twilio hoặc Twilio trả lỗi
     */
    public void sendMessage(String to, String body) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", to);
        form.add("From", props.getFromNumber());
        form.add("Body", body);
        http.post()
                .uri("/Accounts/{sid}/Messages.json", props.getAccountSid())
                .headers(h -> h.setBasicAuth(props.getAccountSid(), props.getAuthToken()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .toBodilessEntity();
    }
}
