package com.weather.authen.security;

import com.weather.authen.config.AppProperties;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.service.SocialLoginService;
import com.weather.commons.exception.AppException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Sau khi Google/Microsoft xác thực thành công: tạo/liên kết tài khoản, cấp JWT và redirect về FE.
 * Token được đặt trong URL fragment (#...) để không bị gửi lên server hay ghi vào access log.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2LoginSuccessHandler implements AuthenticationSuccessHandler {

    private final SocialLoginService socialLoginService;
    private final OAuth2ProfileExtractor profileExtractor;
    private final AppProperties appProperties;
    private final RequestMessages messages;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        String redirectBase = appProperties.getFrontendUrl() + appProperties.getOauth2RedirectPath();
        String target;
        // Handler chạy trong filter chain (trước DispatcherServlet): đặt ngôn ngữ theo LocaleResolver để
        // message trong service (vd. tên mặc định của tài khoản mới) đúng ngôn ngữ của request.
        LocaleContext previousLocale = LocaleContextHolder.getLocaleContext();
        LocaleContextHolder.setLocale(messages.locale(request));
        try {
            OAuth2AuthenticationToken token = (OAuth2AuthenticationToken) authentication;
            var profile = profileExtractor.extract(token.getAuthorizedClientRegistrationId(), token.getPrincipal());
            AuthResponse auth = socialLoginService.login(profile);
            target = redirectBase
                    + "#access_token=" + encode(auth.accessToken())
                    + "&refresh_token=" + encode(auth.refreshToken())
                    + "&expires_in=" + auth.expiresIn()
                    + "&provider=" + encode(profile.provider().name());
        } catch (AppException e) {
            target = errorTarget(request, redirectBase, e.getMessageKey(), e.getArgs());
        } catch (Exception e) {
            log.error("Lỗi xử lý đăng nhập OAuth2", e);
            target = errorTarget(request, redirectBase, "auth.social.loginFailed");
        } finally {
            // Phiên HTTP chỉ dùng tạm cho luồng OAuth2, hệ thống xác thực bằng JWT nên hủy ngay.
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            SecurityContextHolder.clearContext();
            LocaleContextHolder.setLocaleContext(previousLocale);
        }
        response.sendRedirect(target);
    }

    /**
     * error_code: mã message cố định (vd. auth.social.emailExists) để FE tự dịch;
     * error: nội dung đã dịch theo Accept-Language của trình duyệt, dùng khi FE không có bản dịch cho mã đó.
     */
    private String errorTarget(HttpServletRequest request, String redirectBase, String code, Object... args) {
        return redirectBase + "#error_code=" + encode(code) + "&error=" + encode(messages.get(request, code, args));
    }

    private static String encode(String v) {
        return URLEncoder.encode(v, StandardCharsets.UTF_8);
    }
}
