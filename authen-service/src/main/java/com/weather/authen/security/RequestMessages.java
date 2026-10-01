package com.weather.authen.security;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.LocaleResolver;

import java.util.Locale;

/**
 * Tra message cho code chạy trong security filter chain (entry point, OAuth2 handler), nơi DispatcherServlet
 * chưa đặt LocaleContextHolder theo LocaleResolver. Ngôn ngữ lấy trực tiếp từ request qua LocaleResolver
 * (Accept-Language, chỉ vi/en, mặc định vi) thay vì locale của JVM.
 */
@Component
@RequiredArgsConstructor
public class RequestMessages {

    private final LocaleResolver localeResolver;
    private final MessageSource messageSource;

    public Locale locale(HttpServletRequest request) {
        return localeResolver.resolveLocale(request);
    }

    public String get(HttpServletRequest request, String code, Object... args) {
        return messageSource.getMessage(code, args, code, locale(request));
    }
}
