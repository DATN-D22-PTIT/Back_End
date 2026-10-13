package com.weather.service1.service;

import com.weather.service1.dto.request.CommuteWindowsRequest;
import com.weather.service1.dto.request.FavoritesRequest;
import com.weather.service1.dto.response.FavoritesResponse;

/**
 * Địa điểm yêu thích và khung giờ đi làm của người dùng đăng nhập (user_preferences, _id = userId từ header X-User-Id do
 * gateway gắn). Thiếu userId -> 401 error.unauthorized. Chỉ ghi watchedRegionCodes / commuteWindows / updatedAt ($set).
 * Mọi thao tác trả {@link FavoritesResponse}: các tỉnh đã lưu kèm thời tiết hiện tại (region_weather_current) và cảnh báo
 * đang hiệu lực ({@link AdvisoryService#activeByRegion()}), cùng khung giờ đi làm (chưa lưu -> khung mặc định).
 */
public interface FavoriteService {

    /** Địa điểm yêu thích hiện có (chưa có bản ghi -> danh sách rỗng). */
    FavoritesResponse get(String userId);

    /**
     * Thay danh sách tỉnh yêu thích: bỏ khoảng trắng, bỏ mã trùng (giữ thứ tự); quá app.geo.max-favorites mã -> 400
     * geo.favorites.tooMany; mã không phải tỉnh / thành phố -> 400 geo.favorites.region.invalid.
     */
    FavoritesResponse saveRegions(String userId, FavoritesRequest request);

    /** Thay khung giờ đi làm (kiểm tra như {@link AdvisoryService#validateWindows(java.util.List)}). */
    FavoritesResponse saveCommuteWindows(String userId, CommuteWindowsRequest request);
}
