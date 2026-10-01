package com.weather.gateway.component;

import com.weather.gateway.config.GatewayI18nProperties;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import java.util.List;
import java.util.Locale;

/**
 * Tra message của gateway theo ngôn ngữ của request (Accept-Language, chỉ các ngôn ngữ trong
 * app.i18n.supported-locales, không có thì app.i18n.default-locale).
 */
@Component
public class GatewayMessages {

    private final MessageSource messageSource;
    private final Locale defaultLocale;
    private final List<String> supportedLanguages;

    public GatewayMessages(MessageSource messageSource, GatewayI18nProperties properties) {
        this.messageSource = messageSource;
        this.defaultLocale = Locale.forLanguageTag(properties.defaultLocale().trim());
        this.supportedLanguages = properties.supportedLocales().stream()
                .map(tag -> Locale.forLanguageTag(tag.trim()).getLanguage())
                .toList();
    }

    /** Message đã dịch theo ngôn ngữ của request; khóa không tồn tại thì trả lại chính khóa đó. */
    public String get(ServerWebExchange exchange, String code) {
        return messageSource.getMessage(code, null, code, resolveLocale(exchange));
    }

    /**
     * Ngôn ngữ đầu tiên được hỗ trợ trong Accept-Language (theo thứ tự ưu tiên q), không có thì ngôn ngữ mặc định.
     * Dùng danh sách đầy đủ thay vì chỉ {@code exchange.getLocaleContext()} (chỉ trả locale đầu tiên),
     * để "fr, en;q=0.8" vẫn ra en.
     */
    public Locale resolveLocale(ServerWebExchange exchange) {
        try {
            for (Locale l : exchange.getRequest().getHeaders().getAcceptLanguageAsLocales()) {
                if (supportedLanguages.contains(l.getLanguage())) {
                    return Locale.forLanguageTag(l.getLanguage());
                }
            }
        } catch (IllegalArgumentException e) {
            // Header Accept-Language sai định dạng: dùng mặc định.
        }
        return defaultLocale;
    }
}
