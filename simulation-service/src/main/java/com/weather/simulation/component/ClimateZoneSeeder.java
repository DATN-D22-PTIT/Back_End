package com.weather.simulation.component;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.simulation.model.MeteorologicalZone;
import com.weather.simulation.repository.MeteorologicalZoneRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Seed 7 vùng khí hậu của Việt Nam (B1-B4, N1-N3, theo phân vùng của KTTV) vào meteorological_zones khi khởi động, CHỈ khi
 * collection còn rỗng (không ghi đè chỉnh sửa của quản trị viên). Dữ liệu: classpath:seed/climate-zones.json (cùng nội dung với
 * database/mongodb/03_seed_weather_db.js). Mỗi tỉnh (34 tỉnh sau sáp nhập 2025) thuộc đúng một vùng theo tỉnh lỵ.
 */
@Slf4j
@Component
@Order(10)
@RequiredArgsConstructor
public class ClimateZoneSeeder implements ApplicationRunner {

    static final String SEED_RESOURCE = "seed/climate-zones.json";

    private final MeteorologicalZoneRepository repository;
    private final ObjectMapper objectMapper;

    @Override
    public void run(ApplicationArguments args) {
        try {
            seedIfEmpty();
        } catch (RuntimeException | IOException e) {
            // Không làm hỏng khởi động: API /zones trả danh sách rỗng cho tới khi seed được.
            log.warn("Không seed được meteorological_zones: {}", e.getMessage());
        }
    }

    /** Seed khi collection rỗng; trả số vùng đã ghi (0 nếu đã có dữ liệu). */
    public int seedIfEmpty() throws IOException {
        if (repository.count() > 0) {
            return 0;
        }
        List<MeteorologicalZone> zones = load();
        Instant now = Instant.now();
        zones.forEach(z -> z.setUpdatedAt(now));
        repository.saveAll(zones);
        log.info("Đã seed {} vùng khí hậu vào meteorological_zones", zones.size());
        return zones.size();
    }

    /** Đọc file seed và kiểm tra mỗi tỉnh chỉ thuộc một vùng. */
    public List<MeteorologicalZone> load() throws IOException {
        try (InputStream in = new ClassPathResource(SEED_RESOURCE).getInputStream()) {
            List<MeteorologicalZone> zones = objectMapper.readValue(in, new TypeReference<List<MeteorologicalZone>>() {
            });
            Set<String> seen = new HashSet<>();
            for (MeteorologicalZone z : zones) {
                for (String code : z.getRegionCodes()) {
                    if (!seen.add(code)) {
                        throw new IllegalStateException("Tỉnh " + code + " thuộc nhiều hơn một vùng khí hậu");
                    }
                }
            }
            return zones;
        }
    }
}
