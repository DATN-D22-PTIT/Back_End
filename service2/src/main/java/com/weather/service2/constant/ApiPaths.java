package com.weather.service2.constant;

/** Đường dẫn API của service2 (đi qua api-gateway: /api/v1/locations/**, /api/v1/forecast/**). */
public final class ApiPaths {

    public static final String LOCATIONS = "/api/v1/locations";
    public static final String FORECAST = "/api/v1/forecast";

    /**
     * Job đồng bộ nội bộ (chỉ ADMIN, gọi service-to-service từ simulation-service; gateway KHÔNG định tuyến /internal/**):
     * GET danh sách job theo nguồn, POST {@link #INTERNAL_JOB_RUN} chạy ngay các job của một nguồn.
     */
    public static final String INTERNAL_JOBS = "/internal/jobs";
    /** Chạy ngay các job của một nguồn, tương đối với {@link #INTERNAL_JOBS}. */
    public static final String INTERNAL_JOB_RUN = "/{sourceCode}/run";

    private ApiPaths() {
    }
}
