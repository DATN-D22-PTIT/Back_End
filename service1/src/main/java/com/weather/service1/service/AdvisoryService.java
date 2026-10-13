package com.weather.service1.service;

import com.weather.service1.dto.response.AdvisoryItemResponse;
import com.weather.service1.dto.response.AdvisoryListResponse;
import com.weather.service1.dto.response.RegionAdvisoryResponse;
import com.weather.service1.model.Advisory;
import com.weather.service1.model.CommuteOutlook;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.DailyOutlook;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Cảnh báo / gợi ý 48 giờ tới (app.advisory.horizon-hours) từ dự báo theo giờ của service2 (GET /api/v1/forecast/hourly, chuỗi
 * của từng tỉnh giữ ở Hazelcast advisories) theo luật của {@link com.weather.service1.component.AdvisoryRules}.
 * type / level / verdict là mã cố định; title / message dịch theo Accept-Language.
 */
public interface AdvisoryService {

    /**
     * Cảnh báo đang hiệu lực của 34 tỉnh, sắp theo level giảm dần rồi from. Kết quả đánh giá (chưa dịch) cache ở Hazelcast
     * advisories trong app.advisory.cache-ttl; job dự báo nạp xong làm mới ngay ({@link #refresh()}).
     */
    AdvisoryListResponse all();

    /**
     * Cảnh báo của một tỉnh (chuỗi đã cache, thiếu thì gọi service2 cho tỉnh đó) kèm mưa trong khung giờ đi làm của hôm nay / ngày mai. Khung giờ:
     * tham số {@code commute} ("HH:mm-HH:mm,..."), không có thì khung đã lưu của người dùng {@code userId} (nếu có), không có
     * nữa thì app.advisory.commute.windows. Tỉnh không tồn tại -> 404 boundary.province.notFound; {@code commute} sai -> 400
     * advisory.commute.invalid.
     */
    RegionAdvisoryResponse region(String regionCode, String commute, String userId);

    /** Cảnh báo đang hiệu lực (đã dịch) theo mã tỉnh, chỉ tỉnh có cảnh báo; cùng nguồn cache với {@link #all()}. */
    Map<String, List<AdvisoryItemResponse>> activeByRegion();

    /**
     * Cảnh báo đang hiệu lực / sắp tới (to &gt; hiện tại, chưa dịch) theo mã tỉnh, chỉ tỉnh có cảnh báo, mức cao nhất trước; cùng
     * nguồn cache với {@link #all()} (dùng để sinh thông báo).
     */
    Map<String, List<Advisory>> activeAdvisories();

    /**
     * Mưa trong các khung giờ đi làm {@code windows} (đã hợp lệ) của hôm nay / ngày mai tại một tỉnh, từ chuỗi dự báo đã cache
     * (không gọi service2; chưa có chuỗi -> rỗng). Cùng luật với commute của {@link #region}.
     */
    List<CommuteOutlook> commuteOutlook(String regionCode, List<CommuteWindow> windows);

    /**
     * Tóm tắt dự báo ngày {@code date} (giờ địa phương) của một tỉnh cho bản tin sáng: chuỗi đã cache, thiếu thì gọi service2 cho
     * tỉnh đó; kèm cảnh báo đang hiệu lực giao với ngày đó. Không có dữ liệu nhiệt độ của ngày -> empty.
     */
    Optional<DailyOutlook> dailyOutlook(String regionCode, LocalDate date);

    /**
     * Kiểm tra khung giờ đi làm: 1 tới app.advisory.commute.max-windows khung, giờ "HH:mm", start &lt; end; sai -> 400
     * advisory.commute.invalid. Trả các khung đã bỏ khoảng trắng, sắp theo giờ bắt đầu.
     */
    List<CommuteWindow> validateWindows(List<CommuteWindow> windows);

    /** Khung giờ đi làm mặc định (app.advisory.commute.windows). */
    List<CommuteWindow> defaultWindows();

    /** Đánh giá lại cảnh báo của 34 tỉnh từ chuỗi dự báo đã cache và ghi đè cache; lỗi chỉ ghi log. */
    void refresh();

    /**
     * Lượt job: lấy dự báo theo giờ của 34 tỉnh từ service2 (tuần tự, nghỉ app.advisory.forecast-service.request-delay giữa hai
     * tỉnh), tỉnh lỗi giữ chuỗi trước, rồi {@link #refresh()}. Không ném lỗi. Trả số tỉnh lấy được (-1 nếu đang chạy).
     */
    int runRefreshJob();
}
