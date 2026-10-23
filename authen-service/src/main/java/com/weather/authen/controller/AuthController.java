package com.weather.authen.controller;

import com.weather.authen.config.SecurityConfig;
import com.weather.authen.dto.request.ChangePasswordRequest;
import com.weather.authen.dto.request.GoogleTokenLoginRequest;
import com.weather.authen.dto.request.LoginRequest;
import com.weather.authen.dto.request.RefreshTokenRequest;
import com.weather.authen.dto.request.RegisterRequest;
import com.weather.authen.dto.request.SendOtpRequest;
import com.weather.authen.dto.request.UpdateProfileRequest;
import com.weather.authen.dto.request.VerifyOtpRequest;
import com.weather.authen.dto.response.AuditLogResponse;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.dto.response.PageResponse;
import com.weather.authen.dto.response.ProviderResponse;
import com.weather.authen.dto.response.SendOtpResponse;
import com.weather.authen.dto.response.UserResponse;
import com.weather.authen.model.AuditAction;
import com.weather.authen.service.AuditLogService;
import com.weather.authen.service.AuthService;
import com.weather.authen.service.GoogleTokenLoginService;
import com.weather.authen.service.OtpService;
import com.weather.authen.service.SocialLoginService;
import com.weather.authen.service.TokenService;
import com.weather.commons.dto.ApiResponse;
import com.weather.commons.i18n.Messages;
import com.weather.security.jwt.JwtUserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping(SecurityConfig.AUTH_BASE)
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final OtpService otpService;
    private final TokenService tokenService;
    private final SocialLoginService socialLoginService;
    private final GoogleTokenLoginService googleTokenLoginService;
    private final AuditLogService auditLogService;
    private final Messages messages;

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ok("auth.register.success", authService.register(request));
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ok("auth.login.success", authService.login(request));
    }

    @PostMapping("/refresh")
    public ApiResponse<AuthResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ApiResponse.ok(tokenService.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(@Valid @RequestBody RefreshTokenRequest request) {
        tokenService.revoke(request.refreshToken());
        return ok("auth.logout.success", null);
    }

    /** Đăng xuất khỏi tất cả thiết bị. */
    @PostMapping("/logout-all")
    public ApiResponse<Void> logoutAll(@AuthenticationPrincipal JwtUserPrincipal principal) {
        tokenService.logoutAll(principal.userId());
        return ok("auth.logoutAll.success", null);
    }

    @GetMapping("/me")
    public ApiResponse<UserResponse> me(@AuthenticationPrincipal JwtUserPrincipal principal) {
        return ApiResponse.ok(authService.getProfile(principal.userId()));
    }

    @PutMapping("/me")
    public ApiResponse<UserResponse> updateProfile(@AuthenticationPrincipal JwtUserPrincipal principal,
                                                   @Valid @RequestBody UpdateProfileRequest request) {
        return ok("auth.profile.updated", authService.updateProfile(principal.userId(), request));
    }

    /**
     * Lịch sử hoạt động của chính người dùng (UC6.6): chỉ nhật ký do người dùng này thực hiện, mới nhất trước. Lọc theo
     * action, khoảng thời gian from / to (cùng định dạng với trang quản trị); page từ 0, size mặc định / tối đa như quản trị.
     */
    @GetMapping("/me/audit-logs")
    public ApiResponse<PageResponse<AuditLogResponse>> myAuditLogs(@AuthenticationPrincipal JwtUserPrincipal principal,
                                                                   @RequestParam(required = false) AuditAction action,
                                                                   @RequestParam(required = false) String from,
                                                                   @RequestParam(required = false) String to,
                                                                   @RequestParam(defaultValue = "0") int page,
                                                                   @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(auditLogService.searchOwn(principal.userId(), action, from, to, page, size));
    }

    @PostMapping("/change-password")
    public ApiResponse<AuthResponse> changePassword(@AuthenticationPrincipal JwtUserPrincipal principal,
                                                    @Valid @RequestBody ChangePasswordRequest request) {
        return ok("auth.password.changed", authService.changePassword(principal.userId(), request));
    }

    @PostMapping("/otp/send")
    public ApiResponse<SendOtpResponse> sendOtp(@Valid @RequestBody SendOtpRequest request) {
        return ok("auth.otp.sent", otpService.sendOtp(request));
    }

    @PostMapping("/otp/verify")
    public ApiResponse<AuthResponse> verifyOtp(@Valid @RequestBody VerifyOtpRequest request) {
        return ok("auth.login.success", otpService.verifyOtp(request));
    }

    /**
     * Đăng nhập Google từ app mobile (Google Sign-In native): nhận Google ID token, trả cặp token giống /login. Web dùng luồng
     * chuyển hướng /oauth2/authorization/google. Public (nằm dưới /oauth2/** trong SecurityConfig).
     */
    @PostMapping("/oauth2/google/token")
    public ApiResponse<AuthResponse> googleTokenLogin(@Valid @RequestBody GoogleTokenLoginRequest request) {
        return ok("auth.login.success", googleTokenLoginService.login(request));
    }

    /** Danh sách SSO provider, FE dùng để hiển thị nút "Đăng nhập với Google / Microsoft". */
    @GetMapping("/providers")
    public ApiResponse<List<ProviderResponse>> providers() {
        return ApiResponse.ok(socialLoginService.providers());
    }

    /** Response thành công kèm mã message và nội dung đã dịch theo Accept-Language. */
    private <T> ApiResponse<T> ok(String code, T data) {
        return ApiResponse.ok(code, messages.get(code), data);
    }
}
