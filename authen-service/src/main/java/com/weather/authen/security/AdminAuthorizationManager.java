package com.weather.authen.security;

import com.weather.authen.model.Role;
import com.weather.authen.service.AdminUserService;
import com.weather.security.jwt.JwtUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * Bảo vệ /api/v1/auth/admin/**: access token phải có vai trò ADMIN (JwtAuthenticationFilter của security-common gắn
 * quyền ROLE_&lt;vai trò&gt;) VÀ tài khoản trong DB vẫn ACTIVE + còn vai trò ADMIN, để việc gỡ quyền / khóa tài khoản
 * có hiệu lực ngay dù access token cũ chưa hết hạn.
 * <p>
 * Chưa đăng nhập (khách) → từ chối → ExceptionTranslationFilter gọi RestAuthenticationEntryPoint (401);
 * đã đăng nhập nhưng không đủ quyền → RestAccessDeniedHandler (401 error.forbidden; 403 chỉ dành cho token hết hạn).
 */
@Component
@RequiredArgsConstructor
public class AdminAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {

    private static final String ADMIN_AUTHORITY = "ROLE_" + Role.ADMIN.name();

    private final AdminUserService adminUserService;

    @Override
    public AuthorizationDecision check(Supplier<Authentication> authentication, RequestAuthorizationContext context) {
        Authentication auth = authentication.get();
        if (auth == null || !(auth.getPrincipal() instanceof JwtUserPrincipal principal)) {
            return new AuthorizationDecision(false);
        }
        boolean adminClaim = auth.getAuthorities().stream().anyMatch(a -> ADMIN_AUTHORITY.equals(a.getAuthority()));
        return new AuthorizationDecision(adminClaim && adminUserService.isActiveAdmin(principal.userId()));
    }
}
