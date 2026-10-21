package com.weather.service2.component;

import com.weather.service2.config.AppProperties;
import org.springframework.stereotype.Component;

import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Khóa theo vùng trong một instance (striped lock: mảng cố định app.forecast.refresh-lock-stripes khóa, chọn theo hash mã
 * vùng), dùng để các request cùng vùng không gọi Open-Meteo trùng nhau. Bộ nhớ cố định (không phình theo số vùng); hai vùng
 * khác nhau thỉnh thoảng trùng khóa chỉ làm chúng chờ nhau, không sai kết quả. Giữa các instance không khóa: ghi dự báo là
 * upsert theo khóa unique nên lượt trùng hiếm hoi vẫn đúng.
 */
@Component
public class RegionLocks {

    private final Lock[] stripes;

    public RegionLocks(AppProperties props) {
        int n = Math.max(1, props.getForecast().getRefreshLockStripes());
        this.stripes = new Lock[n];
        for (int i = 0; i < n; i++) {
            stripes[i] = new ReentrantLock();
        }
    }

    /** Khóa dùng cho vùng {@code regionCode} (cùng mã luôn ra cùng khóa). */
    public Lock forRegion(String regionCode) {
        int h = regionCode == null ? 0 : regionCode.hashCode();
        return stripes[Math.floorMod(h, stripes.length)];
    }
}
