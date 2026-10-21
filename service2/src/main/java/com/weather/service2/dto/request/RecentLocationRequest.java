package com.weather.service2.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body ghi nhận một địa điểm xem gần đây (UC2.2 POST /locations/recent).
 *
 * @param locationId địa điểm đã chọn (mã tỉnh 2 chữ số / xã 5 chữ số)
 * @param query      tùy chọn: từ khóa người dùng gõ khi tìm ra địa điểm này (client chỉ gửi locationId vẫn hợp lệ)
 */
public record RecentLocationRequest(
        @NotBlank(message = "{forecast.location.required}")
        @Pattern(regexp = "^[0-9]{2}([0-9]{3})?$", message = "{location.recent.invalid}")
        String locationId,
        @Size(max = 100, message = "{location.recent.query.long}")
        String query) {
}
