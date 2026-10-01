package com.weather.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * Ngôn ngữ của message lỗi do gateway trả về (app.i18n.*, cùng khóa với commons).
 *
 * @param defaultLocale    ngôn ngữ khi Accept-Language không có / không chứa ngôn ngữ được hỗ trợ
 * @param supportedLocales ngôn ngữ được hỗ trợ; thêm ngôn ngữ mới: tạo {@code i18n/messages_xx.properties} rồi khai báo ở đây
 */
@ConfigurationProperties(prefix = "app.i18n")
public record GatewayI18nProperties(
        @DefaultValue("vi") String defaultLocale,
        @DefaultValue({"vi", "en"}) List<String> supportedLocales) {

    public GatewayI18nProperties {
        supportedLocales = List.copyOf(supportedLocales);
    }
}
