package com.weather.service2.component;

import com.weather.service2.config.AppProperties;
import com.weather.service2.model.AdministrativeBoundary;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Chu kỳ làm mới dự báo theo cấp vùng: tỉnh (mã 2 chữ số, 34 vùng, service1 đọc mỗi giờ) dùng app.forecast.refresh-window /
 * stale-after; xã / phường (mã 5 chữ số, 3.321 vùng, chỉ nạp khi có người xem) dùng commune-refresh-window /
 * commune-stale-after để tiết kiệm hạn mức Open-Meteo.
 */
@Component
public class ForecastRefreshPolicy {

    private final AppProperties.Forecast props;

    public ForecastRefreshPolicy(AppProperties props) {
        this.props = props.getForecast();
    }

    /** true nếu là mã tỉnh (không quá AdministrativeBoundary.PROVINCE_CODE_LENGTH ký tự). */
    public boolean isProvince(String regionCode) {
        return regionCode != null && regionCode.length() <= AdministrativeBoundary.PROVINCE_CODE_LENGTH;
    }

    /** Khoảng tối thiểu giữa hai lượt gọi Open-Meteo cho vùng. */
    public Duration refreshWindow(String regionCode) {
        return isProvince(regionCode) ? props.getRefreshWindow() : props.getCommuneRefreshWindow();
    }

    /** Bản dự báo cũ hơn khoảng này thì response kèm meta.stale = true. */
    public Duration staleAfter(String regionCode) {
        return isProvince(regionCode) ? props.getStaleAfter() : props.getCommuneStaleAfter();
    }
}
