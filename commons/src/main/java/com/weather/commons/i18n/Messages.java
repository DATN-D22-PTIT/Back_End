package com.weather.commons.i18n;

import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

/**
 * Tra message theo ngôn ngữ của request hiện tại (header Accept-Language).
 * Khóa không tồn tại thì trả lại chính khóa đó, để lỗi thiếu bản dịch dễ nhận ra mà không làm hỏng response.
 */
@Component
@RequiredArgsConstructor
public class Messages {

    private final MessageSource messageSource;

    public String get(String code, Object... args) {
        return messageSource.getMessage(code, args, code, LocaleContextHolder.getLocale());
    }

    /** true nếu khóa có bản dịch (dùng để phân biệt khóa message với chuỗi thường). */
    public boolean exists(String code) {
        return code != null && messageSource.getMessage(code, null, null, LocaleContextHolder.getLocale()) != null;
    }
}
