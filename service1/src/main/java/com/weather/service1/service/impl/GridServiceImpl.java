package com.weather.service1.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.component.SpecialZones;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.GeoResources;
import com.weather.service1.model.GridPoint;
import com.weather.service1.repository.GridPointRepository;
import com.weather.service1.service.GridService;
import com.weather.service1.util.GeoJsonUtils;
import com.weather.service1.util.GeoMathUtils;
import lombok.extern.slf4j.Slf4j;
import org.locationtech.jts.geom.prep.PreparedGeometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Lưới điểm thời tiết: điểm cách đều {@code app.weather.grid-spacing} độ nằm trên đất liền Việt Nam
 * (theo ranh giới tỉnh PIP) + 2 điểm biển cho Hoàng Sa / Trường Sa. Mỗi xã được gán sẵn điểm lưới gần tâm xã nhất
 * (đặc khu Hoàng Sa / Trường Sa dùng điểm biển của mình).
 */
@Slf4j
@Service
public class GridServiceImpl implements GridService {

    private final GridPointRepository gridPointRepository;
    private final List<GridPoint> points;
    private final Map<String, GridPoint> byId;
    private final Map<String, String> communeToGrid;

    public GridServiceImpl(GridPointRepository gridPointRepository, ObjectMapper mapper, UnitCatalog catalog, SpecialZones zones,
                           AppProperties props) {
        this.gridPointRepository = gridPointRepository;
        AppProperties.Weather w = props.getWeather();

        Map<String, PreparedGeometry> provinces = new LinkedHashMap<>();
        try (InputStream in = GeoJsonUtils.open(new ClassPathResource(GeoResources.PROVINCES_PIP))) {
            GeoJsonUtils.forEachFeature(mapper, in, f -> provinces.put(f.path("properties").path("code").asText(),
                    PreparedGeometryFactory.prepare(GeoJsonUtils.toJts(f.path("geometry")))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        List<GridPoint> list = new ArrayList<>();
        double step = w.getGridSpacing();
        int rows = (int) Math.floor((w.getGridMaxLat() - w.getGridMinLat()) / step + 1e-9);
        int cols = (int) Math.floor((w.getGridMaxLon() - w.getGridMinLon()) / step + 1e-9);
        for (int i = 0; i <= rows; i++) {
            double lat = GeoMathUtils.round(w.getGridMinLat() + i * step, 4);
            for (int j = 0; j <= cols; j++) {
                double lon = GeoMathUtils.round(w.getGridMinLon() + j * step, 4);
                var point = GeoJsonUtils.point(lon, lat);
                for (Map.Entry<String, PreparedGeometry> p : provinces.entrySet()) {
                    if (p.getValue().covers(point)) {
                        list.add(GridPoint.of(id(lat, lon), lat, lon, p.getKey(), false, null));
                        break;
                    }
                }
            }
        }
        // Điểm biển: đảo chính của 2 đặc khu (tâm xã trong danh mục).
        for (SpecialZones.Zone z : zones.zones()) {
            catalog.commune(z.communeCode()).ifPresent(c -> {
                double lat = GeoMathUtils.round(c.lat(), 4);
                double lon = GeoMathUtils.round(c.lon(), 4);
                list.add(GridPoint.of(id(lat, lon), lat, lon, z.provinceCode(), true, z.communeCode()));
            });
        }
        this.points = Collections.unmodifiableList(list);
        Map<String, GridPoint> ids = new LinkedHashMap<>();
        list.forEach(p -> ids.put(p.getId(), p));
        this.byId = Collections.unmodifiableMap(ids);

        Map<String, String> mapping = new HashMap<>();
        List<GridPoint> land = list.stream().filter(p -> !p.sea()).toList();
        for (UnitCatalog.CommuneInfo c : catalog.communes()) {
            Optional<GridPoint> own = list.stream().filter(p -> c.code().equals(p.getCommuneCode())).findFirst();
            if (own.isPresent()) {
                mapping.put(c.code(), own.get().getId());
                continue;
            }
            GridPoint best = null;
            double bestKm = Double.MAX_VALUE;
            for (GridPoint p : land) {
                double km = GeoMathUtils.distanceKm(c.lat(), c.lon(), p.lat(), p.lon());
                if (km < bestKm) {
                    bestKm = km;
                    best = p;
                }
            }
            if (best != null) {
                mapping.put(c.code(), best.getId());
            }
        }
        this.communeToGrid = Collections.unmodifiableMap(mapping);
        log.info("Lưới thời tiết: {} điểm đất liền + {} điểm biển (bước {}°), gán {} xã",
                land.size(), list.size() - land.size(), step, mapping.size());
    }

    @Override
    public List<GridPoint> points() {
        return points;
    }

    @Override
    public Optional<GridPoint> point(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public Optional<String> gridOf(String communeCode) {
        return Optional.ofNullable(communeToGrid.get(communeCode));
    }

    @Override
    public void persist() {
        if (!points.isEmpty()) {
            gridPointRepository.replaceAll(points);
        }
        log.info("grid_points: {} điểm", points.size());
    }

    static String id(double lat, double lon) {
        return BigDecimal.valueOf(lat).stripTrailingZeros().toPlainString() + ","
                + BigDecimal.valueOf(lon).stripTrailingZeros().toPlainString();
    }
}
