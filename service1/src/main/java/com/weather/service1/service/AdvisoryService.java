package com.weather.service1.service;

import com.weather.service1.dto.response.AdvisoryItemResponse;
import com.weather.service1.dto.response.AdvisoryListResponse;
import com.weather.service1.dto.response.RegionAdvisoryResponse;
import com.weather.service1.model.CommuteWindow;

import java.util.List;
import java.util.Map;

/**
 * Cảnh báo / gợi ý 48 giờ tới (app.advisory.horizon-hours) từ lượt phát hành mới nhất của mỗi tỉnh trong hourly_forecasts
 * (dự báo Open-Meteo, không gọi nguồn ngoài trong luồng request) theo luật của {@link com.weather.service1.component.AdvisoryRules}.
 * type / level / verdict là mã cố định; title / message dịch theo Accept-Language.
 */
public interface AdvisoryService {

    /**
     * Cảnh báo đang hiệu lực của 34 tỉnh, sắp theo level giảm dần rồi from. Kết quả đánh giá (chưa dịch) cache ở Hazelcast
     * advisories trong app.advisory.cache-ttl; job dự báo nạp xong làm mới ngay ({@link #refresh()}).
     */
    AdvisoryListResponse all();

    /**
     * Cảnh báo của một tỉnh (đọc thẳng hourly_forecasts) kèm mưa trong khung giờ đi làm của hôm nay / ngày mai. Khung giờ:
     * tham số {@code commute} ("HH:mm-HH:mm,..."), không có thì khung đã lưu của người dùng {@code userId} (nếu có), không có
     * nữa thì app.advisory.commute.windows. Tỉnh không tồn tại -> 404 boundary.province.notFound; {@code commute} sai -> 400
     * advisory.commute.invalid.
     */
    RegionAdvisoryResponse region(String regionCode, String commute, String userId);

    /** Cảnh báo đang hiệu lực (đã dịch) theo mã tỉnh, chỉ tỉnh có cảnh báo; cùng nguồn cache với {@link #all()}. */
    Map<String, List<AdvisoryItemResponse>> activeByRegion();

    /**
     * Kiểm tra khung giờ đi làm: 1 tới app.advisory.commute.max-windows khung, giờ "HH:mm", start &lt; end; sai -> 400
     * advisory.commute.invalid. Trả các khung đã bỏ khoảng trắng, sắp theo giờ bắt đầu.
     */
    List<CommuteWindow> validateWindows(List<CommuteWindow> windows);

    /** Khung giờ đi làm mặc định (app.advisory.commute.windows). */
    List<CommuteWindow> defaultWindows();

    /** Đánh giá lại cảnh báo của 34 tỉnh và ghi đè cache (gọi sau khi job dự báo ghi dữ liệu mới); lỗi chỉ ghi log. */
    void refresh();
}
