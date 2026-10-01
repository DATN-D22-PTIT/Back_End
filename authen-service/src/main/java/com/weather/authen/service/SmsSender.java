package com.weather.authen.service;

/**
 * Gửi SMS (mã OTP). Chọn cài đặt bằng app.sms.provider: console (dev, chỉ ghi log) | twilio.
 */
public interface SmsSender {

    /**
     * @param phone số điện thoại dạng E.164 (+84...)
     */
    void send(String phone, String message);

    /** true nếu là sender giả lập (không gửi SMS thật). */
    boolean isDevMode();
}
