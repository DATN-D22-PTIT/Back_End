package com.weather.service1.exception;

/**
 * Lỗi khi gọi / đọc phản hồi GDACS (danh sách sự kiện bão, đường đi một lượt): không phản hồi sau các lần thử lại, từ chối yêu
 * cầu, phản hồi sai định dạng. Không bao giờ trả về client: job bão tự bắt, giữ dữ liệu trước và ghi trạng thái FAILED.
 */
public class GdacsException extends RuntimeException {

    public GdacsException(String message, Throwable cause) {
        super(message, cause);
    }
}
