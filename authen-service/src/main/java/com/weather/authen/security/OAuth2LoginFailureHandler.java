package com.weather.authen.security;

import com.weather.authen.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2LoginFailureHandler implements AuthenticationFailureHandler {

    private final AppProperties appProperties;
    private final RequestMessages messages;

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        log.warn("Đăng nhập OAuth2 thất bại: {}", exception.getMessage());
        String code = "auth.social.cancelled";
        // error_code: mã cố định để FE tự dịch; error: nội dung đã dịch theo Accept-Language (dự phòng).
        response.sendRedirect(appProperties.getFrontendUrl() + appProperties.getOauth2RedirectPath()
                + "#error_code=" + encode(code)
                + "&error=" + encode(messages.get(request, code)));
    }

    private static String encode(String v) {
        return URLEncoder.encode(v, StandardCharsets.UTF_8);
    }
}
