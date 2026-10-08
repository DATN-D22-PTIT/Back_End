package com.weather.service1.component;

import com.weather.service1.config.AppProperties;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.FloodLevel;
import com.weather.service1.model.RiverStation;
import com.weather.service1.model.SeaState;
import com.weather.service1.model.StormCategory;
import org.springframework.stereotype.Component;

/**
 * Thang phân cấp thuần (không I/O) dùng chung cho API và luật cảnh báo: trạng thái biển + mức cảnh báo sóng
 * (app.marine.sea-state.*, warning-height, danger-height), cấp bão theo gió duy trì (app.storm.category.*, thang Việt Nam),
 * mức lưu lượng sông so với ngưỡng P90 / P98 của trạm.
 */
@Component
public class HazardScales {

    private final AppProperties.MarineProps marine;
    private final AppProperties.StormCategoryScale storm;

    public HazardScales(AppProperties props) {
        this.marine = props.getMarine();
        this.storm = props.getStorm().getCategory();
    }

    /** Trạng thái biển theo độ cao sóng có nghĩa (m); null -> null. */
    public SeaState seaState(Double waveHeight) {
        if (waveHeight == null) {
            return null;
        }
        AppProperties.SeaStateScale s = marine.getSeaState();
        double h = waveHeight;
        if (h < s.getCalm()) {
            return SeaState.CALM;
        }
        if (h < s.getSmooth()) {
            return SeaState.SMOOTH;
        }
        if (h < s.getSlight()) {
            return SeaState.SLIGHT;
        }
        if (h < s.getModerate()) {
            return SeaState.MODERATE;
        }
        if (h < s.getRough()) {
            return SeaState.ROUGH;
        }
        if (h < s.getVeryRough()) {
            return SeaState.VERY_ROUGH;
        }
        if (h < s.getHigh()) {
            return SeaState.HIGH;
        }
        return h < s.getVeryHigh() ? SeaState.VERY_HIGH : SeaState.PHENOMENAL;
    }

    /** Cảnh báo sóng: DANGER (&ge; danger-height), WARNING (&ge; warning-height, "biển động"), không thì null. */
    public AdvisoryLevel seaWarning(Double waveHeight) {
        if (waveHeight == null) {
            return null;
        }
        if (waveHeight >= marine.getDangerHeight()) {
            return AdvisoryLevel.DANGER;
        }
        return waveHeight >= marine.getWarningHeight() ? AdvisoryLevel.WARNING : null;
    }

    /** Cấp bão theo gió duy trì (km/h); null -> null. */
    public StormCategory stormCategory(Double windKmh) {
        if (windKmh == null) {
            return null;
        }
        double w = windKmh;
        if (w >= storm.getSuperTyphoon()) {
            return StormCategory.SUPER_TYPHOON;
        }
        if (w >= storm.getVerySevereStorm()) {
            return StormCategory.VERY_SEVERE_STORM;
        }
        if (w >= storm.getSevereStorm()) {
            return StormCategory.SEVERE_STORM;
        }
        if (w >= storm.getStorm()) {
            return StormCategory.STORM;
        }
        return w >= storm.getTropicalDepression() ? StormCategory.TROPICAL_DEPRESSION : StormCategory.LOW;
    }

    /** Mức lưu lượng so với ngưỡng của trạm: VERY_HIGH (&ge; P98), HIGH (&ge; P90), NORMAL; thiếu số liệu / ngưỡng -> null. */
    public FloodLevel floodLevel(Double discharge, RiverStation.Thresholds t) {
        if (discharge == null || t == null || t.p90() == null || t.p98() == null) {
            return null;
        }
        if (discharge >= t.p98()) {
            return FloodLevel.VERY_HIGH;
        }
        return discharge >= t.p90() ? FloodLevel.HIGH : FloodLevel.NORMAL;
    }
}
