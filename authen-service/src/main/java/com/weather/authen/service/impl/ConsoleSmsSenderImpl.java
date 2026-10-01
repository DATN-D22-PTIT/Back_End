package com.weather.authen.service.impl;

import com.weather.authen.service.SmsSender;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Sender giả lập cho môi trường dev: chỉ in nội dung SMS ra log.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.sms", name = "provider", havingValue = "console", matchIfMissing = true)
public class ConsoleSmsSenderImpl implements SmsSender {

    @Override
    public void send(String phone, String message) {
        log.info("[SMS-DEV] Gửi tới {}: {}", phone, message);
    }

    @Override
    public boolean isDevMode() {
        return true;
    }
}
