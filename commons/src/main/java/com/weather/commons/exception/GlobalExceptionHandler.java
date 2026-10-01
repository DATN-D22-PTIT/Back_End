package com.weather.commons.exception;

import com.weather.commons.dto.ApiResponse;
import com.weather.commons.i18n.Messages;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.ErrorResponse;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import jakarta.validation.ConstraintViolationException;

import java.util.LinkedHashMap;
import java.util.Map;

/** Chuyển exception thành ApiResponse; message được dịch theo ngôn ngữ của request (Accept-Language). */
@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler {

    private final Messages messages;

    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiResponse<Void>> handleApp(AppException ex) {
        return ResponseEntity.status(ex.getStatus()).body(error(ex.getMessageKey(), ex.getArgs()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        // Message của từng trường đã được Bean Validation dịch qua MessageSource ({khoa.message} trong annotation).
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fe.getField(), fe.getDefaultMessage());
        }
        String code = "error.validation";
        return ResponseEntity.badRequest().body(ApiResponse.error(code, messages.get(code), errors));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadable(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest().body(error("error.body.invalid"));
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, ConstraintViolationException.class})
    public ResponseEntity<ApiResponse<Void>> handleBadParam(Exception ex) {
        return ResponseEntity.badRequest().body(error("error.param.invalid"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleOther(Exception ex) {
        // Lỗi chuẩn của Spring MVC (404 không có route, 405 sai method, 400 thiếu tham số...) giữ nguyên mã lỗi.
        if (ex instanceof ErrorResponse er) {
            HttpStatus status = HttpStatus.valueOf(er.getStatusCode().value());
            String code = switch (status) {
                case NOT_FOUND -> "error.notFound";
                case METHOD_NOT_ALLOWED -> "error.methodNotAllowed";
                case UNSUPPORTED_MEDIA_TYPE -> "error.mediaType";
                default -> status.is4xxClientError() ? "error.badRequest" : "error.internal";
            };
            return ResponseEntity.status(status).body(error(code));
        }
        log.error("Unhandled exception", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error("error.internal"));
    }

    private ApiResponse<Void> error(String code, Object... args) {
        return ApiResponse.error(code, messages.get(code, args));
    }
}
