package com.weather.authen.service.impl;

import com.weather.authen.config.AppProperties;
import com.weather.authen.constant.AuditKeys;
import com.weather.authen.dto.request.SendOtpRequest;
import com.weather.authen.dto.request.VerifyOtpRequest;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.dto.response.SendOtpResponse;
import com.weather.authen.mapper.UserMapper;
import com.weather.authen.model.AuditAction;
import com.weather.authen.model.AuditEvent;
import com.weather.authen.model.LoginMethod;
import com.weather.authen.model.OtpCode;
import com.weather.authen.model.User;
import com.weather.authen.model.UserStatus;
import com.weather.authen.repository.OtpCodeRepository;
import com.weather.authen.repository.UserRepository;
import com.weather.authen.service.AuditLogService;
import com.weather.authen.service.OtpService;
import com.weather.authen.service.SmsSender;
import com.weather.authen.service.TokenService;
import com.weather.authen.util.HashUtils;
import com.weather.authen.util.PhoneUtils;
import com.weather.commons.exception.AppException;
import com.weather.commons.i18n.Messages;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;

import static com.weather.authen.util.AuditUtils.details;

/**
 * Đăng nhập / đăng ký bằng số điện thoại qua mã OTP gửi SMS.
 * <p>
 * Đếm số lần nhập sai ($inc) và tiêu thụ mã (consumed false -> true) đều là thao tác nguyên tử trên
 * một document, nên các request đồng thời không thể vượt quá max-attempts hay dùng một mã hai lần.
 * Ghi nhật ký LOGIN (thành công / mọi lần xác thực thất bại) và REGISTER khi SĐT lần đầu tạo tài khoản.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OtpServiceImpl implements OtpService {

    private static final String OTP_NOT_FOUND = "auth.otp.notFound";

    private final OtpCodeRepository otpCodeRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SmsSender smsSender;
    private final TokenService tokenService;
    private final UserMapper userMapper;
    private final AppProperties appProperties;
    private final Messages messages;
    private final AuditLogService auditLogService;

    @Override
    public SendOtpResponse sendOtp(SendOtpRequest req) {
        AppProperties.Otp cfg = appProperties.getOtp();
        String phone = PhoneUtils.normalize(req.phone());

        otpCodeRepository.findFirstByPhoneOrderByCreatedAtDesc(phone).ifPresent(last -> {
            long elapsed = Duration.between(last.getCreatedAt(), Instant.now()).getSeconds();
            if (elapsed < cfg.getResendIntervalSeconds()) {
                throw AppException.tooManyRequests("auth.otp.resendTooSoon",
                        String.valueOf(cfg.getResendIntervalSeconds() - elapsed));
            }
        });

        // Vô hiệu hóa các mã cũ còn hiệu lực.
        otpCodeRepository.consumeAllActive(phone);

        String code = HashUtils.randomDigits(cfg.getLength());
        Instant now = Instant.now();
        otpCodeRepository.insert(OtpCode.builder()
                .phone(phone)
                .codeHash(passwordEncoder.encode(code))
                .expiresAt(now.plusSeconds(cfg.getTtlSeconds()))
                .attempts(0)
                .consumed(false)
                .createdAt(now)
                .build());

        // Nội dung SMS theo ngôn ngữ của request (Accept-Language).
        smsSender.send(phone, messages.get("auth.otp.sms", code, String.valueOf(cfg.getTtlSeconds() / 60)));

        boolean exposeOtp = appProperties.getSms().isExposeOtpInResponse() && smsSender.isDevMode();
        return new SendOtpResponse(
                PhoneUtils.mask(phone),
                cfg.getTtlSeconds(),
                cfg.getResendIntervalSeconds(),
                userRepository.existsByPhone(phone),
                exposeOtp ? code : null);
    }

    @Override
    public AuthResponse verifyOtp(VerifyOtpRequest req) {
        String phone = PhoneUtils.normalize(req.phone());
        try {
            return verify(req, phone);
        } catch (AppException e) {
            User known = knownUser(phone);
            auditLogService.record(AuditEvent.builder()
                    .actor(known)
                    .userName(known != null ? known.getFullName() : phone)
                    .action(AuditAction.LOGIN)
                    .failure(e.getMessageKey())
                    .after(details(AuditKeys.METHOD, LoginMethod.OTP.name(), AuditKeys.IDENTIFIER, phone))
                    .build());
            throw e;
        }
    }

    /** Tài khoản của SĐT (để ghi nhật ký lần thất bại); lỗi tra cứu không được che lỗi nghiệp vụ gốc. */
    private User knownUser(String phone) {
        try {
            return userRepository.findByPhone(phone).orElse(null);
        } catch (RuntimeException e) {
            log.warn("Không tra được tài khoản cho nhật ký đăng nhập OTP: {}", e.toString());
            return null;
        }
    }

    private AuthResponse verify(VerifyOtpRequest req, String phone) {
        AppProperties.Otp cfg = appProperties.getOtp();

        OtpCode otp = otpCodeRepository.findFirstByPhoneAndConsumedFalseOrderByCreatedAtDesc(phone)
                .orElseThrow(() -> AppException.badRequest(OTP_NOT_FOUND));

        if (otp.getExpiresAt().isBefore(Instant.now())) {
            otpCodeRepository.consume(otp.getId());
            throw AppException.badRequest("auth.otp.expired");
        }
        if (otp.getAttempts() >= cfg.getMaxAttempts()) {
            otpCodeRepository.consume(otp.getId());
            throw AppException.tooManyRequests("auth.otp.tooManyAttempts");
        }
        if (!passwordEncoder.matches(req.code(), otp.getCodeHash())) {
            OtpCode updated = otpCodeRepository.incrementAttempts(otp.getId())
                    .orElseThrow(() -> AppException.badRequest(OTP_NOT_FOUND));
            int remaining = Math.max(0, cfg.getMaxAttempts() - updated.getAttempts());
            throw AppException.badRequest("auth.otp.wrong", remaining);
        }

        // Tiêu thụ nguyên tử: chỉ thành công nếu mã chưa dùng và chưa vượt số lần thử (tính cả request đồng thời).
        if (!otpCodeRepository.consumeIfUsable(otp.getId(), cfg.getMaxAttempts())) {
            throw AppException.badRequest(OTP_NOT_FOUND);
        }

        User user = userRepository.findByPhone(phone).orElseGet(() -> createPhoneUser(phone, req.fullName()));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.unauthorized("auth.account.locked");
        }

        Instant now = Instant.now();
        userRepository.markPhoneVerifiedLogin(user.getId(), now);
        user.setPhoneVerified(true);
        user.setLastLoginAt(now);
        AuthResponse auth = tokenService.issueTokens(user);
        auditLogService.record(AuditEvent.builder()
                .actor(user)
                .action(AuditAction.LOGIN)
                .success()
                .after(details(AuditKeys.METHOD, LoginMethod.OTP.name()))
                .build());
        return auth;
    }

    private User createPhoneUser(String phone, String fullName) {
        String name = StringUtils.hasText(fullName)
                ? fullName.trim()
                : messages.get("auth.user.defaultNameWithPhone", phone.substring(phone.length() - 4));
        User user = userMapper.toNewPhoneUser(phone, name, Instant.now());
        try {
            User created = userRepository.insert(user);
            auditLogService.record(AuditEvent.builder()
                    .actor(created)
                    .action(AuditAction.REGISTER)
                    .targetUser(created)
                    .success()
                    .after(details(AuditKeys.METHOD, LoginMethod.OTP.name()))
                    .build());
            return created;
        } catch (DuplicateKeyException e) {
            // SĐT vừa được đăng ký bởi request khác: dùng luôn tài khoản đó.
            return userRepository.findByPhone(phone).orElseThrow(() -> e);
        }
    }
}
