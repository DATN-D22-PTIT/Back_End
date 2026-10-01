package com.weather.authen.service;

import com.weather.authen.dto.request.SendOtpRequest;
import com.weather.authen.dto.request.VerifyOtpRequest;
import com.weather.authen.dto.response.AuthResponse;
import com.weather.authen.dto.response.SendOtpResponse;

/**
 * Đăng nhập / đăng ký bằng số điện thoại qua mã OTP gửi SMS.
 */
public interface OtpService {

    /** Sinh mã OTP mới (vô hiệu hóa các mã cũ còn hiệu lực) và gửi SMS tới số điện thoại. */
    SendOtpResponse sendOtp(SendOtpRequest req);

    /** Xác thực mã OTP; tạo tài khoản theo SĐT nếu chưa có, rồi cấp cặp token. */
    AuthResponse verifyOtp(VerifyOtpRequest req);
}
