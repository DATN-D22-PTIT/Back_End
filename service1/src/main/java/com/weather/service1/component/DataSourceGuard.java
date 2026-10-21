package com.weather.service1.component;

import com.weather.service1.constant.DataSourceStatus;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.repository.WeatherDataSourceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Kiểm tra nguồn dữ liệu có bị quản trị viên tắt (weather_data_sources.status = INACTIVE) trước khi job định kỳ chạy. Không đọc
 * được trạng thái (Mongo lỗi) hoặc chưa có bản ghi thì coi như đang bật để job vẫn chạy.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataSourceGuard {

    private final WeatherDataSourceRepository dataSourceRepository;

    /** true nếu nguồn {@code sourceCode} đang INACTIVE. */
    public boolean isInactive(String sourceCode) {
        try {
            return dataSourceRepository.findById(sourceCode)
                    .map(WeatherDataSource::getStatus)
                    .map(DataSourceStatus.INACTIVE::equals)
                    .orElse(false);
        } catch (RuntimeException e) {
            log.warn("Không đọc được trạng thái nguồn {}: {}. Vẫn chạy job.", sourceCode, e.getMessage());
            return false;
        }
    }
}
