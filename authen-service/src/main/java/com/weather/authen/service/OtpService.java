package com.weather.authen.service;

import com.weather.authen.config.AppProperties;
import com.weather.authen.dto.request.SendOtpRequest;
import com.weather.authen.dto.request.VerifyOtpRequest;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.dto.response.SendOtpResponse;
import com.weather.authen.entity.OtpCode;
import com.weather.authen.entity.Role;
import com.weather.authen.entity.User;
import com.weather.authen.entity.UserStatus;
import com.weather.authen.repository.OtpCodeRepository;
import com.weather.authen.repository.UserRepository;
import com.weather.authen.service.sms.SmsSender;
import com.weather.authen.util.HashUtils;
import com.weather.authen.util.PhoneUtils;
import com.weather.commons.exception.AppException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * Đăng nhập / đăng ký bằng số điện thoại qua mã OTP gửi SMS.
 * <p>
 * Đếm số lần nhập sai ($inc) và tiêu thụ mã (consumed false -> true) đều là thao tác nguyên tử trên
 * một document, nên các request đồng thời không thể vượt quá max-attempts hay dùng một mã hai lần.
 */
@Service
@RequiredArgsConstructor
public class OtpService {

    private static final String OTP_NOT_FOUND = "Mã OTP không tồn tại hoặc đã được sử dụng";

    private final OtpCodeRepository otpCodeRepository;
    private final UserRepository userRepository;
    private final MongoTemplate mongoTemplate;
    private final PasswordEncoder passwordEncoder;
    private final SmsSender smsSender;
    private final TokenService tokenService;
    private final AppProperties appProperties;

    public SendOtpResponse sendOtp(SendOtpRequest req) {
        AppProperties.Otp cfg = appProperties.getOtp();
        String phone = PhoneUtils.normalize(req.phone());

        otpCodeRepository.findFirstByPhoneOrderByCreatedAtDesc(phone).ifPresent(last -> {
            long elapsed = Duration.between(last.getCreatedAt(), Instant.now()).getSeconds();
            if (elapsed < cfg.getResendIntervalSeconds()) {
                throw AppException.tooManyRequests(
                        "Vui lòng đợi " + (cfg.getResendIntervalSeconds() - elapsed) + " giây trước khi gửi lại mã");
            }
        });

        // Vô hiệu hóa các mã cũ còn hiệu lực.
        mongoTemplate.updateMulti(query(where("phone").is(phone).and("consumed").is(false)),
                new Update().set("consumed", true), OtpCode.class);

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

        smsSender.send(phone, "[Weather Forecast] Ma xac thuc cua ban la " + code
                + ". Ma co hieu luc trong " + (cfg.getTtlSeconds() / 60) + " phut. Khong chia se ma nay.");

        boolean exposeOtp = appProperties.getSms().isExposeOtpInResponse() && smsSender.isDevMode();
        return new SendOtpResponse(
                PhoneUtils.mask(phone),
                cfg.getTtlSeconds(),
                cfg.getResendIntervalSeconds(),
                userRepository.existsByPhone(phone),
                exposeOtp ? code : null);
    }

    public AuthResponse verifyOtp(VerifyOtpRequest req) {
        AppProperties.Otp cfg = appProperties.getOtp();
        String phone = PhoneUtils.normalize(req.phone());

        OtpCode otp = otpCodeRepository.findFirstByPhoneAndConsumedFalseOrderByCreatedAtDesc(phone)
                .orElseThrow(() -> AppException.badRequest(OTP_NOT_FOUND));

        if (otp.getExpiresAt().isBefore(Instant.now())) {
            consume(otp.getId());
            throw AppException.badRequest("Mã OTP đã hết hạn, vui lòng gửi lại mã mới");
        }
        if (otp.getAttempts() >= cfg.getMaxAttempts()) {
            consume(otp.getId());
            throw AppException.tooManyRequests("Nhập sai quá số lần cho phép, vui lòng gửi lại mã mới");
        }
        if (!passwordEncoder.matches(req.code(), otp.getCodeHash())) {
            OtpCode updated = mongoTemplate.findAndModify(
                    query(where("_id").is(otp.getId()).and("consumed").is(false)),
                    new Update().inc("attempts", 1),
                    FindAndModifyOptions.options().returnNew(true),
                    OtpCode.class);
            if (updated == null) {
                throw AppException.badRequest(OTP_NOT_FOUND);
            }
            int remaining = Math.max(0, cfg.getMaxAttempts() - updated.getAttempts());
            throw AppException.badRequest("Mã OTP không đúng, còn " + remaining + " lần thử");
        }

        // Tiêu thụ nguyên tử: chỉ thành công nếu mã chưa dùng và chưa vượt số lần thử (tính cả request đồng thời).
        OtpCode consumed = mongoTemplate.findAndModify(
                query(where("_id").is(otp.getId()).and("consumed").is(false)
                        .and("attempts").lt(cfg.getMaxAttempts())),
                new Update().set("consumed", true),
                OtpCode.class);
        if (consumed == null) {
            throw AppException.badRequest(OTP_NOT_FOUND);
        }

        User user = userRepository.findByPhone(phone).orElseGet(() -> createPhoneUser(phone, req.fullName()));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw AppException.forbidden("Tài khoản đã bị khóa");
        }

        Instant now = Instant.now();
        mongoTemplate.updateFirst(query(where("_id").is(user.getId())),
                new Update().set("phoneVerified", true).set("lastLoginAt", now).set("updatedAt", now),
                User.class);
        user.setPhoneVerified(true);
        user.setLastLoginAt(now);
        return tokenService.issueTokens(user);
    }

    private void consume(String otpId) {
        mongoTemplate.updateFirst(new Query(where("_id").is(otpId)), new Update().set("consumed", true), OtpCode.class);
    }

    private User createPhoneUser(String phone, String fullName) {
        Instant now = Instant.now();
        User user = User.builder()
                .fullName(StringUtils.hasText(fullName)
                        ? fullName.trim()
                        : "Người dùng " + phone.substring(phone.length() - 4))
                .phone(phone)
                .phoneVerified(true)
                .emailVerified(false)
                .status(UserStatus.ACTIVE)
                .createdAt(now)
                .updatedAt(now)
                .build();
        user.addRole(Role.USER);
        try {
            return userRepository.insert(user);
        } catch (DuplicateKeyException e) {
            // SĐT vừa được đăng ký bởi request khác: dùng luôn tài khoản đó.
            return userRepository.findByPhone(phone).orElseThrow(() -> e);
        }
    }
}
