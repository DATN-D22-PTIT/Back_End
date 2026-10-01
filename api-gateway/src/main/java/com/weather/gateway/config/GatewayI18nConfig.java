package com.weather.gateway.config;

import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ResourceBundleMessageSource;

/**
 * Đa ngôn ngữ cho message lỗi do chính gateway trả về (gateway không dùng commons).
 * Message nằm trong {@code i18n/messages*.properties}; ngôn ngữ lấy từ header Accept-Language
 * theo {@link GatewayI18nProperties} (mặc định hỗ trợ vi/en, mặc định vi).
 */
@Configuration
public class GatewayI18nConfig {

    @Bean
    public MessageSource messageSource() {
        return createMessageSource();
    }

    public static MessageSource createMessageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        return source;
    }
}
