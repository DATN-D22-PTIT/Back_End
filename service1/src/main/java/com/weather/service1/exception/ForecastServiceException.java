package com.weather.service1.exception;

/**
 * Lỗi khi gọi / đọc phản hồi dự báo theo giờ của service2 (không có instance, từ chối yêu cầu, không phản hồi sau các lần thử
 * lại, phản hồi sai định dạng hoặc không có mốc giờ). Job cảnh báo tự bắt và giữ dữ liệu trước, không trả về client.
 */
public class ForecastServiceException extends RuntimeException {

    public ForecastServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
