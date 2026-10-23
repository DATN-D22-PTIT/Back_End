package com.weather.authen.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.commons.dto.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Trả 401 (code error.forbidden; quy ước: 403 chỉ dành cho token hết hạn) dạng JSON (message theo Accept-Language) khi người dùng đã đăng nhập nhưng không đủ quyền
 * (vd. không phải ADMIN gọi /api/v1/auth/admin/**).
 */
@Component
@RequiredArgsConstructor
public class RestAccessDeniedHandler implements AccessDeniedHandler {

    private static final String CODE = "error.forbidden";

    private final ObjectMapper objectMapper;
    private final RequestMessages messages;

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        // Quy ước: 403 chỉ dành cho token hết hạn; thiếu quyền trả 401 kèm code error.forbidden.
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), ApiResponse.error(CODE, messages.get(request, CODE)));
    }
}
