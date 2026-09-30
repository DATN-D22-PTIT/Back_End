package com.weather.service1.basemap;

import com.weather.service1.boundary.SpecialZones;
import com.weather.service1.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Cấu hình bản đồ cho frontend: basemap, khung nhìn, lớp thời tiết, radar, nhãn chủ quyền, ghi công dữ liệu.
 */
@Service
@RequiredArgsConstructor
public class MapConfigService {

    static final String STYLE_URL = "/api/v1/map/style.json";

    private final AppProperties props;
    private final LayerConfigService layers;
    private final SpecialZones zones;

    public MapConfig config() {
        AppProperties.Basemap b = props.getMap().getBasemap();
        AppProperties.Radar r = props.getMap().getRadar();

        List<SovereigntyLabel> labels = new ArrayList<>();
        for (SpecialZones.Zone z : zones.zones()) {
            labels.add(new SovereigntyLabel(z.mapLabel(), z.labelLat(), z.labelLon(), 4, "ARCHIPELAGO"));
        }
        labels.add(new SovereigntyLabel("Biển Đông", 13.4, 113.6, 4, "SEA"));

        return new MapConfig(
                new Basemap(b.getProvider(), STYLE_URL, STYLE_URL + "?theme=dark", b.getNativeMaxZoom(), b.getAttribution()),
                new View(List.of(16.2, 106.3), 5.5, 4, 18, List.of(List.of(3.0, 98.0), List.of(25.0, 122.0))),
                props.getMap().getCommuneMinZoom(),
                layers.layers(),
                new Radar(r.isEnabled(), r.getMetadataUrl(), r.getColorScheme(), r.getMaxNativeZoom(), r.getOpacity(), r.getAttribution()),
                labels,
                attributions(b, r));
    }

    private static List<Attribution> attributions(AppProperties.Basemap b, AppProperties.Radar r) {
        return List.of(
                new Attribution("OpenFreeMap / OpenMapTiles / OpenStreetMap", b.getAttribution()),
                new Attribution("Open-Meteo", "Thời tiết: <a href=\"https://open-meteo.com/\" target=\"_blank\" rel=\"noopener\">Open-Meteo.com</a> (CC BY 4.0)"),
                new Attribution("RainViewer", "Radar: " + r.getAttribution()),
                new Attribution("thanglequoc/vietnamese-provinces-database",
                        "Đơn vị hành chính: <a href=\"https://github.com/thanglequoc/vietnamese-provinces-database\" target=\"_blank\" rel=\"noopener\">thanglequoc/vietnamese-provinces-database</a> v5.2.0 (MIT)"),
                new Attribution("NamLee1810", "Thuộc tính 34 tỉnh: NamLee1810"),
                new Attribution("open-admin-data", "Tọa độ xã: open-admin-data (CC BY 4.0)"),
                new Attribution("OpenStreetMap", "Địa danh, tìm kiếm: © <a href=\"https://www.openstreetmap.org/copyright\" target=\"_blank\" rel=\"noopener\">OpenStreetMap contributors</a> (Nominatim, Photon)"));
    }

    public record MapConfig(Basemap basemap, View view, int communeMinZoom, List<LayerConfigService.Layer> layers,
                            Radar radar, List<SovereigntyLabel> sovereigntyLabels, List<Attribution> attributions) {
    }

    public record Basemap(String provider, String styleUrl, String darkStyleUrl, int nativeMaxZoom, String attribution) {
    }

    /** center = [lat, lon], maxBounds = [[lat, lon], [lat, lon]]. */
    public record View(List<Double> center, double zoom, int minZoom, int maxZoom, List<List<Double>> maxBounds) {
    }

    public record Radar(boolean enabled, String metadataUrl, int colorScheme, int maxNativeZoom, double opacity,
                        String attribution) {
    }

    /** kind: ARCHIPELAGO | SEA. */
    public record SovereigntyLabel(String text, double lat, double lon, int minZoom, String kind) {
    }

    public record Attribution(String name, String html) {
    }
}
