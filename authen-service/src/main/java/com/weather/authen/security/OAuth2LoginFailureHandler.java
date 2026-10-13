package com.weather.authen.security;

import com.weather.authen.config.AppProperties;
import com.weather.authen.constant.AuditKeys;
import com.weather.authen.model.AuditAction;
import com.weather.authen.model.AuditEvent;
import com.weather.authen.model.AuthProvider;
import com.weather.authen.model.LoginMethod;
import com.weather.authen.service.AuditLogService;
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

import static com.weather.authen.util.AuditUtils.details;

@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2LoginFailureHandler implements AuthenticationFailureHandler {

    private final AppProperties appProperties;
    private final RequestMessages messages;
    private final AuditLogService auditLogService;

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        log.warn("Đăng nhập OAuth2 thất bại: {}", exception.getMessage());
        String code = "auth.social.cancelled";
        // Chưa có hồ sơ người dùng (hủy / lỗi ở phía nhà cung cấp): chỉ ghi cách đăng nhập theo URL callback.
        auditLogService.record(AuditEvent.builder()
                .action(AuditAction.LOGIN)
                .failure(code)
                .after(details(AuditKeys.METHOD, methodOf(request)))
                .build());
        // error_code: mã cố định để FE tự dịch; error: nội dung đã dịch theo Accept-Language (dự phòng).
        response.sendRedirect(appProperties.getFrontendUrl() + appProperties.getOauth2RedirectPath()
                + "#error_code=" + encode(code)
                + "&error=" + encode(messages.get(request, code)));
    }

    /** Callback có dạng .../login/oauth2/code/{registrationId}; không nhận ra nhà cung cấp thì null. */
    private static String methodOf(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String registrationId = uri == null ? "" : uri.substring(uri.lastIndexOf('/') + 1);
        return AuthProvider.fromRegistrationId(registrationId).map(p -> LoginMethod.of(p).name()).orElse(null);
    }

    private static String encode(String v) {
        return URLEncoder.encode(v, StandardCharsets.UTF_8);
    }
}
