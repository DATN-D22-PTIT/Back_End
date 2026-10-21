package com.weather.simulation.service;

import com.weather.simulation.dto.request.DataSourceCreateRequest;
import com.weather.simulation.dto.request.DataSourceUpdateRequest;
import com.weather.simulation.dto.response.DataSourceResponse;
import com.weather.simulation.dto.response.SourceSyncResponse;

import java.util.List;

/**
 * Nguồn dữ liệu (UC5.5, weather_data_sources). syncSupported = nguồn có job đồng bộ ở service1 / service2
 * (app.jobs.owners). Không có nguồn -> 404 data.source.notFound.
 */
public interface DataSourceService {

    /** Mọi nguồn (sắp theo mã) kèm syncSupported và lượt thu thập gần nhất. */
    List<DataSourceResponse> list();

    DataSourceResponse get(String code);

    /** Thêm nguồn (mã trùng -> 409 data.source.duplicate), trạng thái ACTIVE. */
    DataSourceResponse create(DataSourceCreateRequest request);

    /** Sửa các trường quản trị (không đụng status / lastSyncAt). */
    DataSourceResponse update(String code, DataSourceUpdateRequest request);

    /** Bật / tắt nguồn (ACTIVE | INACTIVE): job của nguồn INACTIVE bỏ qua lượt chạy theo lịch. */
    DataSourceResponse updateStatus(String code, String status);

    /**
     * Đồng bộ ngay: gọi POST /internal/jobs/{code}/run của service sở hữu (qua Eureka), chuyển tiếp {@code authorization}.
     * Không có job -> 409 data.source.sync_unsupported; service sở hữu không chạy / lỗi -> 503 data.source.sync_failed.
     */
    SourceSyncResponse sync(String code, String authorization);

    /** Xóa nguồn không dùng (không có job, chưa có lượt thu thập nào); ngược lại 409 data.source.in_use. */
    void delete(String code);
}
