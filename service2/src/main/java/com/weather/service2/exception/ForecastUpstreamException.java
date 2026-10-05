package com.weather.service2.exception;

/** Lỗi khi gọi nguồn dữ liệu thời tiết (Open-Meteo) - mạng, HTTP, hoặc phản hồi không hợp lệ. */
public class ForecastUpstreamException extends RuntimeException {

    public ForecastUpstreamException(String message, Throwable cause) {
        super(message, cause);
    }
}
