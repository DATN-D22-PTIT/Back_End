package com.weather.authen.service.sms;

public interface SmsSender {

    /**
     * @param phone số điện thoại dạng E.164 (+84...)
     */
    void send(String phone, String message);

    /** true nếu là sender giả lập (không gửi SMS thật). */
    default boolean isDevMode() {
        return false;
    }
}
