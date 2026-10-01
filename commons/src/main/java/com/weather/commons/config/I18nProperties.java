package com.weather.commons.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Ngôn ngữ của message trả về (app.i18n.*), dùng chung cho mọi service dùng commons.
 */
@Data
@ConfigurationProperties(prefix = "app.i18n")
public class I18nProperties {

    /** Ngôn ngữ khi request không có / không hỗ trợ Accept-Language, và cho luồng không có request. */
    private String defaultLocale = "vi";

    /** Ngôn ngữ được hỗ trợ; thêm ngôn ngữ mới: tạo {@code i18n/*_xx.properties} rồi khai báo ở đây. */
    private List<String> supportedLocales = new ArrayList<>(List.of("vi", "en"));
}
