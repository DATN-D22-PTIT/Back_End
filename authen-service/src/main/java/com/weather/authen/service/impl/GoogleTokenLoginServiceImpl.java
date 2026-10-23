package com.weather.authen.service.impl;

import com.weather.authen.client.GoogleIdTokenClient;
import com.weather.authen.constant.AuditKeys;
import com.weather.authen.dto.request.GoogleTokenLoginRequest;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.model.AuditAction;
import com.weather.authen.model.AuditEvent;
import com.weather.authen.model.AuthProvider;
import com.weather.authen.model.LoginMethod;
import com.weather.authen.security.OAuth2ProfileExtractor;
import com.weather.authen.service.AuditLogService;
import com.weather.authen.service.GoogleTokenLoginService;
import com.weather.authen.service.SocialLoginService;
import com.weather.commons.exception.AppException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.stereotype.Service;

import static com.weather.authen.util.AuditUtils.details;

/**
 * Đăng nhập Google từ app mobile: GoogleIdTokenClient kiểm tra ID token, OAuth2ProfileExtractor chuẩn hóa claim thành hồ sơ,
 * SocialLoginService đăng nhập (cùng logic với SSO trên web). Token bị từ chối cũng ghi nhật ký LOGIN thất bại.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GoogleTokenLoginServiceImpl implements GoogleTokenLoginService {

    private static final String NOT_CONFIGURED = "auth.google.notConfigured";
    private static final String INVALID_TOKEN = "auth.google.idTokenInvalid";
    private static final String EXPIRED_TOKEN = "auth.google.idTokenExpired";
    private static final String UNAVAILABLE = "auth.google.unavailable";

    private final GoogleIdTokenClient googleIdTokenClient;
    private final OAuth2ProfileExtractor profileExtractor;
    private final SocialLoginService socialLoginService;
    private final AuditLogService auditLogService;

    @Override
    public AuthResponse login(GoogleTokenLoginRequest request) {
        if (!googleIdTokenClient.isConfigured()) {
            throw AppException.serviceUnavailable(NOT_CONFIGURED);
        }
        Jwt jwt;
        try {
            jwt = googleIdTokenClient.verify(request.idToken().trim());
        } catch (JwtValidationException e) {
            // Chữ ký đúng, chỉ hết hạn -> 403 theo quy ước (client lấy ID token mới); sai iss / aud / sub... -> 401.
            boolean expired = GoogleIdTokenClient.isExpiredOnly(e);
            log.info("Google ID token bị từ chối ({}): {}", expired ? "hết hạn" : "không hợp lệ", e.getMessage());
            recordFailure(expired ? EXPIRED_TOKEN : INVALID_TOKEN);
            throw expired ? AppException.tokenExpired(EXPIRED_TOKEN) : AppException.unauthorized(INVALID_TOKEN);
        } catch (BadJwtException e) {
            // Sai định dạng / chữ ký / iss / aud / hết hạn: lỗi của token, không lộ chi tiết cho client.
            log.info("Google ID token bị từ chối: {}", e.getMessage());
            recordFailure(INVALID_TOKEN);
            throw AppException.unauthorized(INVALID_TOKEN);
        } catch (JwtException e) {
            // Không tải được khóa công khai của Google (mạng / Google lỗi): lỗi phía máy chủ.
            log.warn("Không kiểm tra được Google ID token: {}", e.getMessage());
            throw AppException.serviceUnavailable(UNAVAILABLE);
        }
        return socialLoginService.login(profileExtractor.extract(AuthProvider.GOOGLE, jwt.getClaims()));
    }

    private void recordFailure(String code) {
        auditLogService.record(AuditEvent.builder()
                .action(AuditAction.LOGIN)
                .failure(code)
                .after(details(AuditKeys.METHOD, LoginMethod.GOOGLE.name()))
                .build());
    }
}
