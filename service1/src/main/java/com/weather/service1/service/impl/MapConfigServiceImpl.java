package com.weather.service1.service.impl;

import com.weather.commons.i18n.Messages;
import com.weather.service1.component.SpecialZones;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.MapThemes;
import com.weather.service1.constant.WeatherSources;
import com.weather.service1.dto.response.LayerConfigResponse;
import com.weather.service1.dto.response.MapConfigResponse;
import com.weather.service1.service.LayerConfigService;
import com.weather.service1.service.MapConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * Dựng cấu hình bản đồ từ app.map.* (basemap, khung nhìn, radar, nhãn chủ quyền), weather_layer_configs và vùng đặc khu;
 * nhãn dịch qua {@link Messages}.
 */
@Service
@RequiredArgsConstructor
public class MapConfigServiceImpl implements MapConfigService {

    private static final String KIND_ARCHIPELAGO = "ARCHIPELAGO";
    private static final String KIND_SEA = "SEA";

    private final AppProperties props;
    private final LayerConfigService layers;
    private final SpecialZones zones;
    private final Messages messages;

    @Override
    public MapConfigResponse config() {
        AppProperties.MapProps map = props.getMap();
        AppProperties.Basemap b = map.getBasemap();
        AppProperties.Radar r = map.getRadar();
        AppProperties.View v = map.getView();
        AppProperties.Sovereignty s = map.getSovereignty();

        List<MapConfigResponse.SovereigntyLabel> labels = new ArrayList<>();
        for (SpecialZones.Zone z : zones.zones()) {
            labels.add(new MapConfigResponse.SovereigntyLabel(label("map.sovereignty." + z.zone(), z.mapLabel()), z.labelLat(),
                    z.labelLon(), s.getLabelMinZoom(), KIND_ARCHIPELAGO));
        }
        labels.add(new MapConfigResponse.SovereigntyLabel(messages.get("map.sovereignty.EAST_SEA"), s.getEastSeaLabelLat(),
                s.getEastSeaLabelLon(), s.getLabelMinZoom(), KIND_SEA));

        String basemapAttribution = text(b.getAttribution());
        String radarAttribution = text(r.getAttribution());
        return new MapConfigResponse(
                new MapConfigResponse.Basemap(b.getProvider(), b.getStyleUrl(), darkStyleUrl(b.getStyleUrl()), b.getNativeMaxZoom(),
                        basemapAttribution),
                new MapConfigResponse.View(v.getCenter(), v.getZoom(), v.getMinZoom(), v.getMaxZoom(), v.getMaxBounds()),
                map.getCommuneMinZoom(),
                localizedLayers(),
                new MapConfigResponse.Radar(r.isEnabled(), r.getMetadataUrl(), r.getColorScheme(), r.getMaxNativeZoom(), r.getOpacity(), radarAttribution),
                labels,
                attributions(basemapAttribution, radarAttribution));
    }

    /** URL style bản tối: URL style + ?theme=dark. */
    private static String darkStyleUrl(String styleUrl) {
        return UriComponentsBuilder.fromUriString(styleUrl).queryParam(MapThemes.PARAM, MapThemes.DARK).build().toUriString();
    }

    /** Tên lớp theo khóa map.layer.<key>.label; lớp không có khóa (thêm mới trong DB) giữ displayName của DB. */
    private List<LayerConfigResponse> localizedLayers() {
        return layers.layers().stream()
                .map(l -> l.withLabel(label("map.layer." + l.key() + ".label", l.label())))
                .toList();
    }

    private List<MapConfigResponse.Attribution> attributions(String basemapAttribution, String radarAttribution) {
        return List.of(
                new MapConfigResponse.Attribution("OpenFreeMap / OpenMapTiles / OpenStreetMap", basemapAttribution),
                new MapConfigResponse.Attribution(WeatherSources.OPEN_METEO_LABEL, messages.get("map.attribution.openMeteo")),
                new MapConfigResponse.Attribution("RainViewer", messages.get("map.attribution.radar", radarAttribution)),
                new MapConfigResponse.Attribution(WeatherSources.OPEN_METEO_MARINE_LABEL, messages.get("map.attribution.marine")),
                new MapConfigResponse.Attribution(WeatherSources.OPEN_METEO_GLOFAS_LABEL, messages.get("map.attribution.glofas")),
                new MapConfigResponse.Attribution(WeatherSources.GDACS_LABEL, messages.get("map.attribution.gdacs")),
                new MapConfigResponse.Attribution("thanglequoc/vietnamese-provinces-database", messages.get("map.attribution.provinces")),
                new MapConfigResponse.Attribution("NamLee1810", messages.get("map.attribution.provinceAttributes")),
                new MapConfigResponse.Attribution("open-admin-data", messages.get("map.attribution.communeCoords")),
                new MapConfigResponse.Attribution("OpenStreetMap", messages.get("map.attribution.osm")));
    }

    private String label(String code, String fallback) {
        return messages.exists(code) ? messages.get(code) : fallback;
    }

    /** Giá trị cấu hình có thể là khóa message (dịch được) hoặc HTML cố định. */
    private String text(String value) {
        return value != null && messages.exists(value) ? messages.get(value) : value;
    }
}
