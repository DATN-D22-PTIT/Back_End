package com.weather.authen.controller;

import com.weather.authen.config.SecurityConfig;
import com.weather.authen.dto.request.ChangePasswordRequest;
import com.weather.authen.dto.request.LoginRequest;
import com.weather.authen.dto.request.RefreshTokenRequest;
import com.weather.authen.dto.request.RegisterRequest;
import com.weather.authen.dto.request.SendOtpRequest;
import com.weather.authen.dto.request.UpdateProfileRequest;
import com.weather.authen.dto.request.VerifyOtpRequest;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.dto.response.ProviderResponse;
import com.weather.authen.dto.response.SendOtpResponse;
import com.weather.authen.dto.response.UserResponse;
import com.weather.authen.entity.AuthProvider;
import com.weather.authen.service.AuthService;
import com.weather.authen.service.OtpService;
import com.weather.authen.service.TokenService;
import com.weather.commons.dto.ApiResponse;
import com.weather.security.jwt.JwtUserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping(SecurityConfig.AUTH_BASE)
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final OtpService otpService;
    private final TokenService tokenService;
    private final ObjectProvider<ClientRegistrationRepository> clientRegistrations;

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok("Đăng ký thành công", authService.register(request));
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok("Đăng nhập thành công", authService.login(request));
    }

    @PostMapping("/refresh")
    public ApiResponse<AuthResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ApiResponse.ok(tokenService.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(@Valid @RequestBody RefreshTokenRequest request) {
        tokenService.revoke(request.refreshToken());
        return ApiResponse.ok("Đăng xuất thành công", null);
    }

    /** Đăng xuất khỏi tất cả thiết bị. */
    @PostMapping("/logout-all")
    public ApiResponse<Void> logoutAll(@AuthenticationPrincipal JwtUserPrincipal principal) {
        tokenService.revokeAll(principal.userId());
        return ApiResponse.ok("Đã đăng xuất khỏi tất cả thiết bị", null);
    }

    @GetMapping("/me")
    public ApiResponse<UserResponse> me(@AuthenticationPrincipal JwtUserPrincipal principal) {
        return ApiResponse.ok(authService.getProfile(principal.userId()));
    }

    @PutMapping("/me")
    public ApiResponse<UserResponse> updateProfile(@AuthenticationPrincipal JwtUserPrincipal principal,
                                                   @Valid @RequestBody UpdateProfileRequest request) {
        return ApiResponse.ok("Đã lưu thông tin cá nhân", authService.updateProfile(principal.userId(), request));
    }

    @PostMapping("/change-password")
    public ApiResponse<AuthResponse> changePassword(@AuthenticationPrincipal JwtUserPrincipal principal,
                                                    @Valid @RequestBody ChangePasswordRequest request) {
        return ApiResponse.ok("Đổi mật khẩu thành công", authService.changePassword(principal.userId(), request));
    }

    @PostMapping("/otp/send")
    public ApiResponse<SendOtpResponse> sendOtp(@Valid @RequestBody SendOtpRequest request) {
        return ApiResponse.ok("Đã gửi mã OTP", otpService.sendOtp(request));
    }

    @PostMapping("/otp/verify")
    public ApiResponse<AuthResponse> verifyOtp(@Valid @RequestBody VerifyOtpRequest request) {
        return ApiResponse.ok("Đăng nhập thành công", otpService.verifyOtp(request));
    }

    /** Danh sách SSO provider, FE dùng để hiển thị nút "Đăng nhập với Google / Microsoft". */
    @GetMapping("/providers")
    public ApiResponse<List<ProviderResponse>> providers() {
        ClientRegistrationRepository repo = clientRegistrations.getIfAvailable();
        List<ProviderResponse> result = Arrays.stream(AuthProvider.values())
                .map(p -> {
                    ClientRegistration reg = repo == null ? null : repo.findByRegistrationId(p.getRegistrationId());
                    return new ProviderResponse(
                            p.getRegistrationId(),
                            reg != null ? reg.getClientName() : p.name(),
                            SecurityConfig.OAUTH2_AUTHORIZATION_BASE + "/" + p.getRegistrationId(),
                            isConfigured(reg));
                })
                .toList();
        return ApiResponse.ok(result);
    }

    private static boolean isConfigured(ClientRegistration reg) {
        if (reg == null) {
            return false;
        }
        String id = reg.getClientId();
        return id != null && !id.isBlank() && !id.startsWith("your-");
    }
}
