package com.weather.service1.seeder;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.component.DefaultLayerCatalog;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.config.MongoIndexInitializer;
import com.weather.service1.constant.GeoResources;
import com.weather.service1.constant.MongoCollections;
import com.weather.service1.mapper.AdministrativeBoundaryMapper;
import com.weather.service1.mapper.LandmarkMapper;
import com.weather.service1.model.AdministrativeBoundary;
import com.weather.service1.model.Landmark;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.repository.AdministrativeBoundaryRepository;
import com.weather.service1.repository.LandmarkRepository;
import com.weather.service1.repository.WeatherDataSourceRepository;
import com.weather.service1.repository.WeatherLayerConfigRepository;
import com.weather.service1.repository.support.BulkResult;
import com.weather.service1.util.GeoJsonUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Seed dữ liệu địa lý khi khởi động (idempotent, không bao giờ làm hỏng startup):
 * index theo hợp đồng chung, collection time-series weather_grid_data ({@link MongoIndexInitializer}),
 * ranh giới 34 tỉnh + 3.321 xã (PIP), địa danh, cấu hình lớp bản đồ mặc định, nguồn OPEN_METEO.
 * <p>Chạy trong {@link SmartInitializingSingleton} (trước khi Tomcat nhận request) để reverse / search không bao giờ
 * thấy administrative_boundaries rỗng rồi cache kết quả "ngoài Việt Nam".
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GeoSeeder implements SmartInitializingSingleton {

    private static final Instant EFFECTIVE_FROM = Instant.parse("2025-07-01T00:00:00Z");
    private static final String SOURCE_PROVINCE = "service1/geo/pip/provinces-pip (thanglequoc v5.2.0) + NamLee1810";
    private static final String SOURCE_COMMUNE = "service1/geo/pip/communes-pip (thanglequoc v5.2.0)";
    private static final String SOURCE_LANDMARK = "service1/geo/landmarks.json";
    private static final int BATCH = 200;
    private static final TypeReference<Map<String, Object>> GEOMETRY_TYPE = new TypeReference<>() {
    };

    private final MongoIndexInitializer indexInitializer;
    private final AdministrativeBoundaryRepository boundaryRepository;
    private final LandmarkRepository landmarkRepository;
    private final WeatherLayerConfigRepository layerConfigRepository;
    private final WeatherDataSourceRepository dataSourceRepository;
    private final DefaultLayerCatalog defaultLayers;
    private final AdministrativeBoundaryMapper boundaryMapper;
    private final LandmarkMapper landmarkMapper;
    private final ObjectMapper mapper;
    private final UnitCatalog catalog;
    private final AppProperties props;
    private volatile boolean ready;

    /** true khi seed đã chạy xong (kể cả khi một bước lỗi). */
    public boolean isReady() {
        return ready;
    }

    @Override
    public void afterSingletonsInstantiated() {
        try {
            seed();
        } finally {
            ready = true;
        }
    }

    void seed() {
        long start = System.currentTimeMillis();
        step("index", indexInitializer::ensureCollectionsAndIndexes);
        step("tỉnh", this::upsertProvinces);
        step("xã", this::upsertCommunes);
        step("địa danh", this::seedLandmarks);
        step("lớp bản đồ", this::seedLayerConfigs);
        step("nguồn dữ liệu", this::seedDataSource);
        step("đồng bộ tên tỉnh", this::syncProvinceNames);
        try {
            log.info("Seed địa lý xong sau {} ms: administrative_boundaries tỉnh={}, xã={}; landmarks={}; weather_layer_configs={}",
                    System.currentTimeMillis() - start,
                    boundaryRepository.countByLevel(AdministrativeBoundary.LEVEL_PROVINCE),
                    boundaryRepository.countByLevel(AdministrativeBoundary.LEVEL_COMMUNE),
                    landmarkRepository.count(), layerConfigRepository.count());
        } catch (RuntimeException e) {
            log.warn("Không đếm được dữ liệu sau seed: {}", e.getMessage());
        }
    }

    private void step(String name, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.error("Seed '{}' lỗi, bỏ qua để service vẫn khởi động: {}", name, e.toString());
        }
    }

    // ---------------------------------------------------------------- ranh giới

    void upsertProvinces() {
        String version = resourceVersion(GeoResources.PROVINCES_PIP);
        if (upToDate(AdministrativeBoundary.LEVEL_PROVINCE, version, catalog.provinces().size())) {
            log.info("Ranh giới tỉnh đã đúng phiên bản {}, bỏ qua", version);
            return;
        }
        List<AdministrativeBoundary> provinces = new ArrayList<>();
        readFeatures(GeoResources.PROVINCES_PIP, f -> {
            String code = f.path("properties").path("code").asText();
            UnitCatalog.ProvinceInfo p = catalog.province(code).orElse(null);
            if (p == null) {
                log.warn("Tỉnh {} có trong provinces-pip nhưng không có trong provinces.geojson, bỏ qua", code);
                return;
            }
            provinces.add(boundaryMapper.toProvinceBoundary(p, geometry(f), SOURCE_PROVINCE, version, EFFECTIVE_FROM));
        });
        BulkResult stats = logRejected(MongoCollections.ADMINISTRATIVE_BOUNDARIES, boundaryRepository.upsertProvinces(provinces));
        log.info("Ranh giới tỉnh: {} feature, upsert {}, cập nhật {}, bị từ chối {}", provinces.size(), stats.upserted(), stats.modified(), stats.rejected());
    }

    void upsertCommunes() {
        String version = resourceVersion(GeoResources.COMMUNES_PIP);
        if (upToDate(AdministrativeBoundary.LEVEL_COMMUNE, version, catalog.communes().size())) {
            log.info("Ranh giới xã đã đúng phiên bản {}, bỏ qua", version);
            return;
        }
        List<AdministrativeBoundary> batch = new ArrayList<>();
        BulkResult[] total = {BulkResult.EMPTY};
        int[] features = {0};
        readFeatures(GeoResources.COMMUNES_PIP, f -> {
            JsonNode props = f.path("properties");
            String code = props.path("code").asText();
            UnitCatalog.CommuneInfo c = catalog.commune(code).orElse(null);
            if (c == null) {
                log.warn("Xã {} có trong communes-pip nhưng không có trong communes/*.geojson, bỏ qua", code);
                return;
            }
            batch.add(boundaryMapper.toCommuneBoundary(c, geometry(f), SOURCE_COMMUNE, version, EFFECTIVE_FROM));
            features[0]++;
            if (batch.size() >= BATCH) {
                total[0] = total[0].plus(logRejected(MongoCollections.ADMINISTRATIVE_BOUNDARIES, boundaryRepository.upsertCommunes(batch)));
                batch.clear();
            }
        });
        total[0] = total[0].plus(logRejected(MongoCollections.ADMINISTRATIVE_BOUNDARIES, boundaryRepository.upsertCommunes(batch)));
        log.info("Ranh giới xã: {} feature, upsert {}, cập nhật {}, bị từ chối {}", features[0], total[0].upserted(), total[0].modified(), total[0].rejected());
    }

    // ---------------------------------------------------------------- địa danh, lớp bản đồ, nguồn

    void seedLandmarks() {
        List<Landmark> landmarks = new ArrayList<>();
        try (InputStream in = new ClassPathResource(GeoResources.LANDMARKS).getInputStream()) {
            for (JsonNode l : mapper.readTree(in)) {
                landmarks.add(landmarkMapper.toModel(l, SOURCE_LANDMARK, Instant.now()));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Không đọc được geo/landmarks.json", e);
        }
        BulkResult stats = logRejected(MongoCollections.LANDMARKS, landmarkRepository.replaceAll(landmarks));
        log.info("Địa danh: {} bản ghi, thêm mới {}, bị từ chối {}", landmarks.size(), stats.upserted(), stats.rejected());
    }

    /** Chỉ thêm lớp còn thiếu ($setOnInsert): không ghi đè cấu hình quản trị viên đã sửa. */
    void seedLayerConfigs() {
        BulkResult stats = logRejected(MongoCollections.WEATHER_LAYER_CONFIGS,
                layerConfigRepository.insertMissing(defaultLayers.models(Instant.now())));
        if (stats.upserted() > 0) {
            log.info("Đã thêm {} cấu hình lớp bản đồ mặc định", stats.upserted());
        }
    }

    void seedDataSource() {
        Instant now = Instant.now();
        WeatherDataSource source = WeatherDataSource.openMeteo(props.getWeather().getOpenMeteoUrl(), now);
        source.setStatus("ACTIVE");
        source.setLastSyncAt(null);
        source.setUpdatedAt(now);
        dataSourceRepository.insertIfAbsent(source);
    }

    void syncProvinceNames() {
        Map<String, String> names = new HashMap<>();
        for (AdministrativeBoundary b : boundaryRepository.findNamesByLevel(AdministrativeBoundary.LEVEL_PROVINCE)) {
            names.put(b.getId(), b.getName());
        }
        catalog.updateProvinceNames(names);
    }

    // ---------------------------------------------------------------- tiện ích

    /** Đã có đủ bản ghi mang đúng phiên bản dữ liệu (hash file PIP) thì không ghi lại (khởi động nhanh). */
    private boolean upToDate(String level, String version, int expected) {
        long current = boundaryRepository.countByLevelAndSourceVersion(level, version);
        return expected > 0 && current >= expected;
    }

    private static String resourceVersion(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(in.readAllBytes());
            return java.util.HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("Không đọc được " + path, e);
        }
    }

    private void readFeatures(String path, java.util.function.Consumer<JsonNode> consumer) {
        try (InputStream in = GeoJsonUtils.open(new ClassPathResource(path))) {
            GeoJsonUtils.forEachFeature(mapper, in, consumer);
        } catch (IOException e) {
            throw new IllegalStateException("Không đọc được " + path, e);
        }
    }

    /** Hình học GeoJSON của feature, giữ nguyên cấu trúc và kiểu số (số nguyên -> int, số thực -> double). */
    private Map<String, Object> geometry(JsonNode feature) {
        return mapper.convertValue(feature.path("geometry"), GEOMETRY_TYPE);
    }

    /** Ghi log các bản ghi bị MongoDB từ chối trong một lượt bulk (vd. hình học không hợp lệ); trả lại chính kết quả. */
    private static BulkResult logRejected(String collection, BulkResult result) {
        for (BulkResult.Rejection r : result.rejections()) {
            String msg = r.message();
            log.warn("{}: bản ghi {} bị từ chối (code {}): {}", collection, r.id(), r.code(),
                    msg.length() > 300 ? msg.substring(0, 300) + "..." : msg);
        }
        return result;
    }
}
