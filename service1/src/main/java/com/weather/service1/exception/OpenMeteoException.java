package com.weather.service1.exception;

/**
 * Lỗi khi gọi / đọc phản hồi Open-Meteo (/v1/forecast, Air Quality, Marine hoặc Flood API): từ chối yêu cầu, không phản hồi
 * sau các lần thử lại, phản hồi sai định dạng / không có dữ liệu. Không bao giờ trả về client: job nạp nền tự bắt và ghi trạng
 * thái FAILED; API chất lượng không khí bắt rồi trả bản cache cũ hoặc 503 airQuality.unavailable.
 */
public class OpenMeteoException extends RuntimeException {

    public OpenMeteoException(String message, Throwable cause) {
        super(message, cause);
    }
}
