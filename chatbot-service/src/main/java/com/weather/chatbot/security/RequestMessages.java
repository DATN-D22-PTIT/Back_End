package com.weather.chatbot.security;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.LocaleResolver;

import java.util.Locale;

/** Tra message i18n theo Accept-Language của request trong security handler. */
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
