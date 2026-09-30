package com.weather.authen.service.sms;

import com.weather.authen.config.AppProperties;
import com.weather.commons.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Gửi SMS thật qua Twilio Messages API.
 * Bật bằng app.sms.provider=twilio và khai báo account-sid / auth-token / from-number.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.sms", name = "provider", havingValue = "twilio")
public class TwilioSmsSender implements SmsSender {

    private static final String BASE_URL = "https://api.twilio.com/2010-04-01";

    private final AppProperties.Twilio cfg;
    private final RestClient restClient;

    public TwilioSmsSender(AppProperties appProperties) {
        this.cfg = appProperties.getSms().getTwilio();
        this.restClient = RestClient.builder().baseUrl(BASE_URL).build();
    }

    @Override
    public void send(String phone, String message) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", phone);
        form.add("From", cfg.getFromNumber());
        form.add("Body", message);
        try {
            restClient.post()
                    .uri("/Accounts/{sid}/Messages.json", cfg.getAccountSid())
                    .headers(h -> h.setBasicAuth(cfg.getAccountSid(), cfg.getAuthToken()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            log.error("Gửi SMS qua Twilio thất bại tới {}", phone, e);
            throw new AppException(HttpStatus.BAD_GATEWAY, "Không gửi được SMS, vui lòng thử lại sau");
        }
    }
}
