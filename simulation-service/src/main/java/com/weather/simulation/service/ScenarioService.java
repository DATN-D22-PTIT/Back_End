package com.weather.simulation.service;

import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.dto.request.ScenarioRequest;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.dto.response.ScenarioResponse;

/**
 * Kịch bản mô phỏng (UC3.1, UC3.6). Chủ sở hữu hoặc ADMIN mới xem / sửa / xóa được (khác -> 403 error.forbidden, không có
 * -> 404 simulation.scenario.notFound).
 */
public interface ScenarioService {

    /**
     * Tạo kịch bản READY: kiểm tra tham số / khoảng thời gian / số tỉnh, phân giải vùng (PROVINCE, ZONE, CUSTOM với
     * $geoIntersects trên ranh giới tỉnh; vùng tự vẽ không giao tỉnh nào -> 400 simulation.area.empty).
     */
    ScenarioResponse create(JwtUserPrincipal user, ScenarioRequest request);

    /** Kịch bản của người gọi (all = true: của mọi người, chỉ ADMIN), mới tạo trước. */
    PageResponse<ScenarioResponse> list(JwtUserPrincipal user, boolean all, Integer page, Integer size);

    ScenarioResponse get(JwtUserPrincipal user, String id);

    /** Thay toàn bộ nội dung kịch bản (cùng quy tắc kiểm tra như tạo mới). Kịch bản theo đợt thời tiết không
     * sửa được -> 400 simulation.event.notEditable. */
    ScenarioResponse update(JwtUserPrincipal user, String id, ScenarioRequest request);

    /** Xóa kịch bản cùng mọi phiên, kết quả, đánh giá của nó. */
    void delete(JwtUserPrincipal user, String id);
}
