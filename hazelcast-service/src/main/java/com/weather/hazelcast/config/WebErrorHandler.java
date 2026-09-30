package com.weather.hazelcast.config;

import com.weather.commons.dto.ApiResponse;
import jakarta.servlet.ServletException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Giữ đúng status cho lỗi tầng web (404 sai đường dẫn, 405 sai method, ...).
 * Chạy trước GlobalExceptionHandler của commons, nơi handler Exception chung sẽ biến chúng thành 500.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class WebErrorHandler {

    @ExceptionHandler({ServletException.class, ErrorResponseException.class})
    public ResponseEntity<ApiResponse<Void>> handleWeb(Exception ex) {
        HttpStatusCode status = ex instanceof ErrorResponse er
                ? er.getStatusCode()
                : HttpStatus.INTERNAL_SERVER_ERROR;
        String message = switch (status.value()) {
            case 404 -> "Không tìm thấy đường dẫn";
            case 405 -> "Phương thức không được hỗ trợ";
            case 500 -> "Lỗi hệ thống, vui lòng thử lại sau";
            default -> "Yêu cầu không hợp lệ";
        };
        return ResponseEntity.status(status).body(ApiResponse.error(message));
    }
}
