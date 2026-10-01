package com.weather.service1.exception;

/**
 * Lỗi khi gọi / đọc phản hồi Open-Meteo (từ chối yêu cầu, không phản hồi sau các lần thử lại, phản hồi sai định dạng).
 * Chỉ xảy ra trong job nạp thời tiết nền, job tự bắt và ghi trạng thái FAILED, không bao giờ trả về client.
 */
public class OpenMeteoException extends RuntimeException {

    public OpenMeteoException(String message, Throwable cause) {
        super(message, cause);
    }
}
