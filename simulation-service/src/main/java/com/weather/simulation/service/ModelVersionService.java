package com.weather.simulation.service;

import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.dto.request.ModelRequest;
import com.weather.simulation.dto.response.EngineStatusResponse;
import com.weather.simulation.dto.response.ModelVersionResponse;

import java.util.List;

/**
 * Phiên bản model AI (UC5.4, ai_model_versions). Không có model -> 404 data.model.notFound. loaded = đang được ai-engine nạp
 * (false nếu engine không chạy).
 */
public interface ModelVersionService {

    /** Danh sách theo mục đích / trạng thái (null = không lọc), mới tạo trước. */
    List<ModelVersionResponse> list(String purpose, String status);

    ModelVersionResponse get(String id);

    /** Đăng ký model mới ở trạng thái DRAFT; trùng name + version -> 409 data.model.duplicate. */
    ModelVersionResponse create(JwtUserPrincipal user, ModelRequest request);

    /**
     * Sửa model; bản DEPLOYED không đổi được artifactPath / purpose (409 data.model.artifact_locked); trùng name + version
     * với bản khác -> 409 data.model.duplicate.
     */
    ModelVersionResponse update(String id, ModelRequest request);

    /**
     * Đổi trạng thái (TESTING | DEPLOYED | RETIRED). DEPLOYED: đặt deployedAt, bản DEPLOYED trước đó cùng mục đích -> RETIRED.
     * Sau đó yêu cầu ai-engine nạp lại model (không bắt buộc thành công).
     */
    ModelVersionResponse updateStatus(String id, String status);

    /**
     * Xóa model DRAFT / RETIRED chưa được phiên nào dùng; ngược lại 409 data.model.delete_status / data.model.in_use.
     */
    void delete(String id);

    /** Trạng thái ai-engine (cache ngắn app.ai-engine.health-cache-ttl). */
    EngineStatusResponse engineStatus();
}
