package com.weather.simulation.component;

import com.weather.simulation.config.AppProperties;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.model.AdministrativeBoundary;
import com.weather.simulation.repository.AdministrativeBoundaryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Tra cứu đơn vị hành chính (tên, tâm, cấp, tỉnh cha). Danh mục tỉnh (34 bản ghi) được giữ trong bộ nhớ
 * app.simulation.region-cache-ttl; xã / phường đọc theo lô khi cần.
 */
@Component
@RequiredArgsConstructor
public class RegionLookup {

    private final AdministrativeBoundaryRepository repository;
    private final AppProperties props;

    private volatile Map<String, AdministrativeBoundary> provinces = Map.of();
    private volatile Instant loadedAt = Instant.EPOCH;

    /** Các tỉnh theo mã (sắp tăng theo mã). */
    public Map<String, AdministrativeBoundary> provinces() {
        Instant now = Instant.now();
        if (provinces.isEmpty() || !loadedAt.plus(props.getSimulation().getRegionCacheTtl()).isAfter(now)) {
            Map<String, AdministrativeBoundary> map = new LinkedHashMap<>();
            repository.findMetaByLevel(SimulationStatuses.LEVEL_PROVINCE).stream()
                    .sorted((a, b) -> a.getId().compareTo(b.getId()))
                    .forEach(b -> map.put(b.getId(), b));
            provinces = Map.copyOf(map);
            loadedAt = now;
            return map;
        }
        return provinces;
    }

    /** Tỉnh theo mã. */
    public Optional<AdministrativeBoundary> province(String code) {
        return code == null ? Optional.empty() : Optional.ofNullable(provinces().get(code));
    }

    /** Đơn vị theo mã (tỉnh lấy từ bộ nhớ, còn lại đọc DB); mã không tồn tại bị bỏ qua. */
    public Map<String, AdministrativeBoundary> find(Collection<String> codes) {
        Map<String, AdministrativeBoundary> out = new HashMap<>();
        if (codes == null || codes.isEmpty()) {
            return out;
        }
        Map<String, AdministrativeBoundary> all = provinces();
        List<String> missing = codes.stream().filter(c -> c != null && !all.containsKey(c)).distinct().toList();
        codes.stream().filter(all::containsKey).forEach(c -> out.put(c, all.get(c)));
        if (!missing.isEmpty()) {
            repository.findMetaByIdIn(missing).forEach(b -> out.put(b.getId(), b));
        }
        return out;
    }

    /** Tên theo mã; mã không tồn tại không có trong kết quả. */
    public Map<String, String> names(Collection<String> codes) {
        Map<String, String> out = new HashMap<>();
        find(codes).forEach((code, b) -> out.put(code, b.getName()));
        return out;
    }
}
