package com.weather.service1.constant;

/** Tên hiển thị của nguồn dữ liệu thời tiết (trường source của API thời tiết, tên trong danh sách ghi công). */
public final class WeatherSources {

    public static final String OPEN_METEO_LABEL = "Open-Meteo";
    /** Chất lượng không khí: Open-Meteo Air Quality API, dữ liệu CAMS (Copernicus Atmosphere Monitoring Service). */
    public static final String OPEN_METEO_CAMS_LABEL = "Open-Meteo (CAMS)";
    /** Dự báo biển: Open-Meteo Marine Weather API. */
    public static final String OPEN_METEO_MARINE_LABEL = "Open-Meteo Marine";
    /** Lưu lượng sông: Open-Meteo Flood API, dữ liệu GloFAS (Copernicus Emergency Management Service). */
    public static final String OPEN_METEO_GLOFAS_LABEL = "Open-Meteo (GloFAS)";
    /** Bão / áp thấp nhiệt đới: Global Disaster Alert and Coordination System (Trung tâm Nghiên cứu chung EC-JRC / Liên Hợp Quốc). */
    public static final String GDACS_LABEL = "GDACS (EC-JRC/UN)";

    private WeatherSources() {
    }
}
