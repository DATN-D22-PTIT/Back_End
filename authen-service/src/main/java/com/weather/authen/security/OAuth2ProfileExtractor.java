package com.weather.authen.security;

import com.weather.authen.model.AuthProvider;
import com.weather.authen.model.SocialProfile;
import com.weather.commons.exception.AppException;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Chuẩn hóa thuộc tính người dùng trả về từ từng nhà cung cấp về {@link SocialProfile}: thông tin người dùng của luồng OAuth2
 * trên web, hoặc claim của Google ID token gửi từ app mobile (cùng tên trường OpenID Connect).
 */
@Component
public class OAuth2ProfileExtractor {

    public SocialProfile extract(String registrationId, OAuth2User oauth2User) {
        AuthProvider provider = AuthProvider.fromRegistrationId(registrationId)
                .orElseThrow(() -> AppException.badRequest("auth.social.providerUnsupported", registrationId));
        return extract(provider, oauth2User.getAttributes());
    }

    /** Hồ sơ từ thuộc tính / claim chuẩn của nhà cung cấp {@code provider}. */
    public SocialProfile extract(AuthProvider provider, Map<String, Object> a) {
        return switch (provider) {
            // Google OpenID Connect: https://developers.google.com/identity/openid-connect/openid-connect#obtainuserinfo
            // (ID token có cùng claim sub / email / email_verified / name / picture).
            case GOOGLE -> new SocialProfile(
                    provider,
                    str(a, "sub"),
                    str(a, "email"),
                    bool(a, "email_verified"),
                    str(a, "name"),
                    str(a, "picture"));

            // Microsoft Graph /me: https://learn.microsoft.com/graph/api/user-get
            // "mail" có thể null với tài khoản cá nhân, khi đó dùng userPrincipalName.
            // Microsoft không đảm bảo email đã xác thực nên không tự liên kết vào tài khoản có sẵn.
            case MICROSOFT -> {
                String email = str(a, "mail");
                if (email == null) {
                    String upn = str(a, "userPrincipalName");
                    email = upn != null && upn.contains("@") && !upn.contains("#EXT#") ? upn : null;
                }
                yield new SocialProfile(
                        provider,
                        str(a, "id"),
                        email,
                        false,
                        str(a, "displayName"),
                        null);
            }
        };
    }

    /** Claim boolean; một số ID token cũ của Google trả chuỗi "true". */
    private static boolean bool(Map<String, Object> attrs, String key) {
        Object v = attrs.get(key);
        return Boolean.TRUE.equals(v) || (v instanceof String s && Boolean.parseBoolean(s));
    }

    private static String str(Map<String, Object> attrs, String key) {
        Object v = attrs.get(key);
        return v == null || v.toString().isBlank() ? null : v.toString();
    }
}
