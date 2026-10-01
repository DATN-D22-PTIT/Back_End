package com.weather.service1.dto.response;

import java.util.List;

/** Cấu hình bản đồ cho frontend (GET /api/v1/map/config). */
public record MapConfigResponse(Basemap basemap, View view, int communeMinZoom, List<LayerConfigResponse> layers,
                                Radar radar, List<SovereigntyLabel> sovereigntyLabels, List<Attribution> attributions) {

    /** Basemap của cấu hình bản đồ: URL style sáng / tối (đã vá) và ghi công. */
    public record Basemap(String provider, String styleUrl, String darkStyleUrl, int nativeMaxZoom, String attribution) {
    }

    /** center = [lat, lon], maxBounds = [[lat, lon], [lat, lon]]. */
    public record View(List<Double> center, double zoom, int minZoom, int maxZoom, List<List<Double>> maxBounds) {
    }

    /** Cấu hình lớp radar mưa (RainViewer). */
    public record Radar(boolean enabled, String metadataUrl, int colorScheme, int maxNativeZoom, double opacity,
                        String attribution) {
    }

    /** kind: ARCHIPELAGO | SEA. */
    public record SovereigntyLabel(String text, double lat, double lon, int minZoom, String kind) {
    }

    /** Ghi công một nguồn dữ liệu (html đã dịch theo Accept-Language). */
    public record Attribution(String name, String html) {
    }
}
