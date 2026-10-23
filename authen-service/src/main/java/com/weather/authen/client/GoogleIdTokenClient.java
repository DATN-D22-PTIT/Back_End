package com.weather.authen.client;

import com.weather.authen.config.AppProperties;
import com.weather.authen.model.AuthProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Kiểm tra Google ID token do app mobile gửi lên (đăng nhập Google native: Credential Manager trên Android, GoogleSignIn trên
 * iOS): chữ ký theo khóa công khai của Google (JWK Set tải qua HTTP, NimbusJwtDecoder tự cache), "iss" là Google, "aud" thuộc
 * danh sách client ID được phép, còn hạn (exp / iat, cho phép lệch app.google-id-token.clock-skew).
 * <p>
 * Danh sách "aud": app.google-id-token.allowed-audiences; để trống thì dùng client-id Web của
 * spring.security.oauth2.client.registration.google (khi đã cấu hình thật, không phải giá trị mẫu your-...).
 */
@Slf4j
@Component
public class GoogleIdTokenClient {

    /** Client-id còn để giá trị mẫu trong cấu hình (chưa cấu hình thật). */
    private static final String PLACEHOLDER_PREFIX = "your-";
    /** Mã lỗi riêng của validator hết hạn, để phân biệt "chỉ hết hạn" với token sai. */
    private static final String EXPIRED_ERROR_CODE = "id_token_expired";

    private final List<String> audiences;
    private final JwtDecoder decoder;

    public GoogleIdTokenClient(AppProperties appProperties, ObjectProvider<ClientRegistrationRepository> registrations) {
        AppProperties.GoogleIdToken config = appProperties.getGoogleIdToken();
        this.audiences = resolveAudiences(config, registrations);
        this.decoder = audiences.isEmpty() ? null : buildDecoder(config, audiences);
        if (audiences.isEmpty()) {
            log.info("Đăng nhập Google bằng ID token (mobile) chưa được cấu hình: chưa có client ID nào.");
        }
    }

    /** Đã có ít nhất một client ID được phép làm "aud". */
    public boolean isConfigured() {
        return decoder != null;
    }

    /**
     * Giải mã và kiểm tra ID token.
     *
     * @throws org.springframework.security.oauth2.jwt.BadJwtException token sai định dạng / chữ ký / iss / aud / hết hạn
     * @throws JwtException không tải được khóa công khai của Google (lỗi phía máy chủ, không phải token sai)
     * @throws IllegalStateException chưa cấu hình ({@link #isConfigured()} = false)
     */
    public Jwt verify(String idToken) {
        if (decoder == null) {
            throw new IllegalStateException("Google ID token login is not configured");
        }
        return decoder.decode(idToken);
    }

    private static List<String> resolveAudiences(AppProperties.GoogleIdToken config,
                                                 ObjectProvider<ClientRegistrationRepository> registrations) {
        List<String> configured = config.getAllowedAudiences().stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .distinct()
                .toList();
        if (!configured.isEmpty()) {
            return configured;
        }
        return Optional.ofNullable(registrations.getIfAvailable())
                .map(repo -> repo.findByRegistrationId(AuthProvider.GOOGLE.getRegistrationId()))
                .map(ClientRegistration::getClientId)
                .filter(id -> StringUtils.hasText(id) && !id.startsWith(PLACEHOLDER_PREFIX))
                .map(List::of)
                .orElse(List.of());
    }

    private static JwtDecoder buildDecoder(AppProperties.GoogleIdToken config, List<String> audiences) {
        NimbusJwtDecoder nimbus = NimbusJwtDecoder.withJwkSetUri(config.getJwkSetUri())
                .restOperations(new RestTemplateBuilder()
                        .setConnectTimeout(config.getConnectTimeout())
                        .setReadTimeout(config.getReadTimeout())
                        .build())
                .build();
        List<String> issuers = List.copyOf(config.getIssuers());
        OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
                expiryValidator(config.getClockSkew()),
                issuedAtValidator(config.getClockSkew()),
                // "iss" có thể là chuỗi có / không có https:// (Google dùng cả hai).
                new JwtClaimValidator<Object>(JwtClaimNames.ISS, iss -> iss != null && issuers.contains(iss.toString())),
                new JwtClaimValidator<Collection<String>>(JwtClaimNames.AUD,
                        aud -> aud != null && aud.stream().anyMatch(audiences::contains)),
                new JwtClaimValidator<Object>(JwtClaimNames.SUB, sub -> sub != null && StringUtils.hasText(sub.toString())));
        nimbus.setJwtValidator(validator);
        return nimbus;
    }

    /**
     * Token bị từ chối CHỈ vì hết hạn (chữ ký, iss, aud, sub đều đúng): theo quy ước của hệ thống trả 403 để client lấy ID token
     * mới; mọi lỗi khác (kể cả vừa hết hạn vừa sai aud) là token sai -> 401.
     */
    public static boolean isExpiredOnly(JwtValidationException e) {
        return !e.getErrors().isEmpty()
                && e.getErrors().stream().allMatch(err -> EXPIRED_ERROR_CODE.equals(err.getErrorCode()));
    }

    /** exp bắt buộc; quá exp + clockSkew -> lỗi {@link #EXPIRED_ERROR_CODE} (khác lỗi invalid_token của các claim khác). */
    private static OAuth2TokenValidator<Jwt> expiryValidator(Duration clockSkew) {
        return jwt -> {
            Instant exp = jwt.getExpiresAt();
            if (exp == null) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "Missing exp", null));
            }
            return Instant.now().minus(clockSkew).isAfter(exp)
                    ? OAuth2TokenValidatorResult.failure(new OAuth2Error(EXPIRED_ERROR_CODE, "Google ID token expired at " + exp, null))
                    : OAuth2TokenValidatorResult.success();
        };
    }

    /** iat (nếu có) không được ở tương lai quá clockSkew. */
    private static OAuth2TokenValidator<Jwt> issuedAtValidator(Duration clockSkew) {
        return jwt -> {
            Instant iat = jwt.getIssuedAt();
            return iat != null && iat.isAfter(Instant.now().plus(clockSkew))
                    ? OAuth2TokenValidatorResult.failure(new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "iat in the future", null))
                    : OAuth2TokenValidatorResult.success();
        };
    }
}
