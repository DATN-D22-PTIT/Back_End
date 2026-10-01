package com.weather.authen.service.impl;

import com.weather.authen.client.TwilioClient;
import com.weather.authen.service.SmsSender;
import com.weather.commons.exception.AppException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * Gửi SMS thật qua Twilio ({@link TwilioClient}).
 * Bật bằng app.sms.provider=twilio và khai báo account-sid / auth-token / from-number.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.sms", name = "provider", havingValue = "twilio")
public class TwilioSmsSenderImpl implements SmsSender {

    private final TwilioClient twilioClient;

    @Override
    public void send(String phone, String message) {
        try {
            twilioClient.sendMessage(phone, message);
        } catch (RestClientException e) {
            log.error("Gửi SMS qua Twilio thất bại tới {}", phone, e);
            throw new AppException(HttpStatus.BAD_GATEWAY, "auth.sms.sendFailed");
        }
    }

    @Override
    public boolean isDevMode() {
        return false;
    }
}
