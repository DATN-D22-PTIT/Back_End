package com.weather.service1.constant;

/** Mã loại (type) và nguồn (source) của một kết quả tìm kiếm địa điểm (SearchResponse.Item). */
public final class SearchCodes {

    public static final String TYPE_PROVINCE = "PROVINCE";
    public static final String TYPE_COMMUNE = "COMMUNE";
    public static final String TYPE_LANDMARK = "LANDMARK";
    public static final String TYPE_POI = "POI";
    public static final String TYPE_ADDRESS = "ADDRESS";

    /** Chỉ mục nội bộ (tỉnh, xã, địa danh của hệ thống). */
    public static final String SOURCE_LOCAL = "LOCAL";
    public static final String SOURCE_PHOTON = "PHOTON";
    public static final String SOURCE_NOMINATIM = "NOMINATIM";

    private SearchCodes() {
    }
}
