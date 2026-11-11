package com.weather.service1.component;

import com.weather.commons.config.I18nProperties;
import com.weather.commons.i18n.Messages;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Dịch tiêu đề / nội dung thông báo từ messageKey + params của notification_events: tiêu đề = khóa {@code <messageKey>.title},
 * nội dung = {@code <messageKey>.content}, cùng đối số params. Phần tử của params là giá trị (chuỗi, số: MessageFormat định dạng
 * số theo ngôn ngữ) hoặc khóa lồng {@code { key, args }} ({@link #ref}) được dịch trước (vd. tiêu đề cảnh báo
 * advisory.heatExtreme.title với peakValue). Bản lưu trong DB (title / content) là ngôn ngữ mặc định app.i18n.default-locale.
 */
@Component
public class NotificationTexts {

    static final String KEY = "key";
    static final String ARGS = "args";
    private static final String TITLE_SUFFIX = ".title";
    private static final String CONTENT_SUFFIX = ".content";

    private final Messages messages;
    private final Locale defaultLocale;

    public NotificationTexts(Messages messages, I18nProperties i18n) {
        this.messages = messages;
        this.defaultLocale = Locale.forLanguageTag(i18n.getDefaultLocale());
    }

    /** Khóa lồng trong params: dịch {@code key} với {@code args} trước khi ghép vào message ngoài. */
    public static Map<String, Object> ref(String key, Object... args) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(KEY, key);
        m.put(ARGS, List.of(args));
        return m;
    }

    /** Tiêu đề theo ngôn ngữ của request hiện tại (Accept-Language). */
    public String title(String messageKey, List<Object> params) {
        return render(messageKey + TITLE_SUFFIX, params);
    }

    /** Nội dung theo ngôn ngữ của request hiện tại (Accept-Language). */
    public String content(String messageKey, List<Object> params) {
        return render(messageKey + CONTENT_SUFFIX, params);
    }

    /** Tiêu đề bằng ngôn ngữ mặc định (lưu vào notification_events.title). */
    public String defaultTitle(String messageKey, List<Object> params) {
        return inDefaultLocale(() -> title(messageKey, params));
    }

    /** Nội dung bằng ngôn ngữ mặc định (lưu vào notification_events.content). */
    public String defaultContent(String messageKey, List<Object> params) {
        return inDefaultLocale(() -> content(messageKey, params));
    }

    /** Tiêu đề bằng ngôn ngữ {@code locale} (thông báo đẩy theo ngôn ngữ của thiết bị; null = mặc định). */
    public String title(String messageKey, List<Object> params, Locale locale) {
        return inLocale(locale, () -> title(messageKey, params));
    }

    /** Nội dung bằng ngôn ngữ {@code locale} (null = mặc định). */
    public String content(String messageKey, List<Object> params, Locale locale) {
        return inLocale(locale, () -> content(messageKey, params));
    }

    private String render(String key, List<Object> params) {
        return messages.get(key, resolve(params));
    }

    private Object[] resolve(List<?> params) {
        if (params == null) {
            return new Object[0];
        }
        List<Object> out = new ArrayList<>(params.size());
        for (Object p : params) {
            if (p instanceof Map<?, ?> m && m.get(KEY) instanceof String nestedKey) {
                Object args = m.get(ARGS);
                out.add(messages.get(nestedKey, resolve(args instanceof List<?> l ? l : List.of())));
            } else {
                out.add(p);
            }
        }
        return out.toArray();
    }

    private String inDefaultLocale(Supplier<String> render) {
        return inLocale(defaultLocale, render);
    }

    private String inLocale(Locale locale, Supplier<String> render) {
        LocaleContext previous = LocaleContextHolder.getLocaleContext();
        try {
            LocaleContextHolder.setLocale(locale == null ? defaultLocale : locale);
            return render.get();
        } finally {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }
}
