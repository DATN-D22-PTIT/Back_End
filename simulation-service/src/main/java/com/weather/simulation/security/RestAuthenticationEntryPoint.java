package com.weather.simulation.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.commons.dto.ApiResponse;
import com.weather.security.jwt.JwtAuthErrors;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Trả lỗi xác thực dạng JSON (ApiResponse, message dịch theo Accept-Language) thay vì redirect trang login mặc định:
 * access token hết hạn -> 403 auth.token.expired, thiếu / sai token -> 401 error.unauthorized.
 */
@Component
@RequiredArgsConstructor
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final String CODE = "error.unauthorized";

    private final ObjectMapper objectMapper;
    private final RequestMessages messages;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        // Token hết hạn (JwtAuthenticationFilter đã đánh dấu) -> 403 auth.token.expired để client làm mới token; còn lại 401.
        boolean expired = JwtAuthErrors.isTokenExpired(request);
        String code = expired ? JwtAuthErrors.TOKEN_EXPIRED_CODE : CODE;
        response.setStatus(expired ? HttpServletResponse.SC_FORBIDDEN : HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(),
                ApiResponse.error(code, messages.get(request, code)));
    }
}
