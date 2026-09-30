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

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        log.warn("Đăng nhập OAuth2 thất bại: {}", exception.getMessage());
        String message = URLEncoder.encode("Đăng nhập bằng tài khoản liên kết thất bại hoặc đã bị hủy",
                StandardCharsets.UTF_8);
        response.sendRedirect(appProperties.getFrontendUrl() + appProperties.getOauth2RedirectPath()
                + "#error=" + message);
    }
}
