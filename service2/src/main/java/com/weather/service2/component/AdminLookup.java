package com.weather.service2.component;

import com.weather.service2.config.AppProperties;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.repository.AdministrativeBoundaryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Định vị toạ độ vào đơn vị hành chính: ưu tiên xã/phường chứa điểm, rồi tỉnh; nếu không nằm trong polygon nào
 * thì lấy xã gần nhất trong bán kính cấu hình.
 */
@Component
@RequiredArgsConstructor
public class AdminLookup {

    private final AdministrativeBoundaryRepository boundaryRepository;
    private final AppProperties props;

    /** Đơn vị chứa điểm, ưu tiên cấp xã/phường (đơn vị nhỏ nhất). */
    public Optional<AdministrativeBoundary> containing(GeoJsonPoint point) {
        Optional<AdministrativeBoundary> commune =
                boundaryRepository.findFirstIntersecting(AdministrativeBoundary.LEVEL_COMMUNE, point);
        if (commune.isPresent()) {
            return commune;
        }
        return boundaryRepository.findFirstIntersecting(AdministrativeBoundary.LEVEL_PROVINCE, point);
    }

    public Optional<AdministrativeBoundary> nearestCommune(GeoJsonPoint point, double maxMeters) {
        return boundaryRepository.findNearest(AdministrativeBoundary.LEVEL_COMMUNE, point, maxMeters);
    }

    /** Kiểm tra nhanh theo bounding box Việt Nam trước khi truy vấn không gian. */
    public boolean inVietnam(double lat, double lon) {
        double[] b = bbox();
        return lon >= b[0] && lat >= b[1] && lon <= b[2] && lat <= b[3];
    }

    private double[] bbox() {
        String s = props.getLocations().getBbox();
        String[] parts = s.split(",");
        double[] b = new double[4];
        for (int i = 0; i < 4 && i < parts.length; i++) {
            try {
                b[i] = Double.parseDouble(parts[i].trim());
            } catch (NumberFormatException ignored) {
                b[i] = 0;
            }
        }
        return b;
    }
}
