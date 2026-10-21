package com.weather.service2.repository;

import com.weather.service2.model.ObservedWeatherHistory;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ObservedWeatherHistoryRepositoryCustom {

    /** Đã có quan trắc cho (vùng, thời điểm) chưa (chống trùng trước khi insert vào time-series). */
    boolean existsAt(String regionCode, Instant observedAt);

    /** Chèn nhiều bản ghi (time-series không hỗ trợ upsert nên phải kiểm tra tồn tại trước). */
    void insertAll(List<ObservedWeatherHistory> records);

    /**
     * Ghi đè quan trắc giờ của một vùng: xóa các bản ghi HOURLY đã có tại đúng các mốc observedAt của {@code records} rồi
     * chèn {@code records} (một bulk có thứ tự). Time-series không hỗ trợ upsert nên thay thế bằng xóa + chèn (MongoDB ≥ 7
     * cho phép xóa theo trường thời gian). Trả số bản ghi đã chèn.
     */
    int replaceHourly(String regionCode, List<ObservedWeatherHistory> records);

    /** Mốc quan trắc theo giờ mới nhất của một vùng (rỗng nếu chưa có). */
    Optional<Instant> findLatestHourlyTime(String regionCode);

    /** Quan trắc theo giờ trong khoảng [from, to), sắp tăng dần. */
    List<ObservedWeatherHistory> findHourly(String regionCode, Instant from, Instant to);
}
