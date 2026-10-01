package com.weather.commons.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

import java.util.Locale;

/**
 * Đa ngôn ngữ cho các service dùng commons.
 *
 * <ul>
 *   <li>Message nằm trong file properties: {@code i18n/common*.properties} (commons, lỗi chung) và
 *       {@code i18n/messages*.properties} (riêng từng service). File không hậu tố là ngôn ngữ mặc định (vi),
 *       {@code _en} là tiếng Anh. Thêm ngôn ngữ mới: tạo {@code *_xx.properties} và khai báo trong
 *       {@code app.i18n.supported-locales}.</li>
 *   <li>Ngôn ngữ lấy từ header {@code Accept-Language}; không có hoặc không hỗ trợ thì dùng mặc định.</li>
 *   <li>Annotation validation dùng khóa dạng {@code message = "{auth.email.required}"}.</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(I18nProperties.class)
@RequiredArgsConstructor
public class I18nConfig {

    private final I18nProperties properties;

    @PostConstruct
    void initDefaultLocale() {
        // Luồng không có request (scheduler, khởi động) dùng ngôn ngữ mặc định thay vì ngôn ngữ của hệ điều hành.
        LocaleContextHolder.setDefaultLocale(defaultLocale());
    }

    @Bean
    public MessageSource messageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        // Message của service đứng trước để có thể ghi đè message chung.
        source.setBasenames("i18n/messages", "i18n/common");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        return source;
    }

    @Bean
    public LocaleResolver localeResolver() {
        AcceptHeaderLocaleResolver resolver = new AcceptHeaderLocaleResolver();
        resolver.setSupportedLocales(properties.getSupportedLocales().stream()
                .map(String::trim).map(Locale::forLanguageTag).toList());
        resolver.setDefaultLocale(defaultLocale());
        return resolver;
    }

    private Locale defaultLocale() {
        return Locale.forLanguageTag(properties.getDefaultLocale());
    }
}
