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

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        String redirectBase = appProperties.getFrontendUrl() + appProperties.getOauth2RedirectPath();
        String target;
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
            target = redirectBase + "#error=" + encode(e.getMessage());
        } catch (Exception e) {
            log.error("Lỗi xử lý đăng nhập OAuth2", e);
            target = redirectBase + "#error=" + encode("Đăng nhập thất bại, vui lòng thử lại");
        } finally {
            // Phiên HTTP chỉ dùng tạm cho luồng OAuth2, hệ thống xác thực bằng JWT nên hủy ngay.
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            SecurityContextHolder.clearContext();
        }
        response.sendRedirect(target);
    }

    private static String encode(String v) {
        return URLEncoder.encode(v, StandardCharsets.UTF_8);
    }
}
