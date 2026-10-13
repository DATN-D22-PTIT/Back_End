package com.weather.service2.component;

import com.weather.service2.config.AppProperties;
import com.weather.service2.model.ThunderRisk;
import com.weather.service2.model.WeatherMetrics;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Heuristic nguy cơ dông theo giờ (luật thuần, ngưỡng app.forecast.thunder.*):
 * <ol>
 *     <li>Mức cơ sở theo CAPE: &lt; cape-low NONE, ≥ cape-low LOW, ≥ cape-moderate MODERATE, ≥ cape-high HIGH,
 *     ≥ cape-very-high VERY_HIGH.</li>
 *     <li>Lifted index ≤ raise-one-lifted-index nâng 1 mức, ≤ raise-two-lifted-index nâng 2 mức (tối đa VERY_HIGH).</li>
 *     <li>Xác suất mưa &lt; low-precipitation-probability: tối đa LOW (khí quyển bất ổn nhưng khó hình thành mây dông).</li>
 *     <li>Mã WMO 95 (dông): ít nhất HIGH; 96 / 99 (dông kèm mưa đá): VERY_HIGH.</li>
 * </ol>
 * Thiếu CAPE và mã thời tiết không phải dông -> null (thiếu số liệu, không phải NONE).
 */
@Component
public class ThunderRiskRules {

    /** Mã WMO dông (không mưa đá). */
    private static final int WMO_THUNDERSTORM = 95;
    /** Mã WMO dông kèm mưa đá nhẹ / nặng. */
    private static final Set<Integer> WMO_THUNDERSTORM_HAIL = Set.of(96, 99);

    private final AppProperties.Thunder props;

    public ThunderRiskRules(AppProperties props) {
        this.props = props.getForecast().getThunder();
    }

    public ThunderRisk evaluate(WeatherMetrics m) {
        return m == null ? null
                : evaluate(m.cape(), m.liftedIndex(), m.precipitationProbability(), m.weatherCode());
    }

    /** precipitationProbability theo 0..1. */
    public ThunderRisk evaluate(Double cape, Double liftedIndex, Double precipitationProbability, Integer weatherCode) {
        ThunderRisk risk = null;
        if (cape != null) {
            risk = base(cape);
            if (liftedIndex != null) {
                if (liftedIndex <= props.getRaiseTwoLiftedIndex()) {
                    risk = risk.raise(2);
                } else if (liftedIndex <= props.getRaiseOneLiftedIndex()) {
                    risk = risk.raise(1);
                }
            }
            if (precipitationProbability != null && precipitationProbability < props.getLowPrecipitationProbability()) {
                risk = ThunderRisk.min(risk, ThunderRisk.LOW);
            }
        }
        if (weatherCode != null) {
            if (WMO_THUNDERSTORM_HAIL.contains(weatherCode)) {
                return ThunderRisk.VERY_HIGH;
            }
            if (weatherCode == WMO_THUNDERSTORM) {
                return ThunderRisk.max(risk, ThunderRisk.HIGH);
            }
        }
        return risk;
    }

    private ThunderRisk base(double cape) {
        if (cape >= props.getCapeVeryHigh()) {
            return ThunderRisk.VERY_HIGH;
        }
        if (cape >= props.getCapeHigh()) {
            return ThunderRisk.HIGH;
        }
        if (cape >= props.getCapeModerate()) {
            return ThunderRisk.MODERATE;
        }
        return cape >= props.getCapeLow() ? ThunderRisk.LOW : ThunderRisk.NONE;
    }
}
