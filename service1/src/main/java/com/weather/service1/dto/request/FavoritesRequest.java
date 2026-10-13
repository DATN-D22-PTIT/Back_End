package com.weather.service1.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Danh sách tỉnh yêu thích (thay toàn bộ danh sách cũ; rỗng = xóa hết). Mã trùng được bỏ, mã không tồn tại -> 400
 * geo.favorites.region.invalid, quá app.geo.max-favorites mã -> 400 geo.favorites.tooMany.
 */
public record FavoritesRequest(
        @NotNull(message = "{geo.favorites.regionCodes.required}")
        List<@NotBlank(message = "{geo.favorites.regionCodes.required}") String> regionCodes) {
}
