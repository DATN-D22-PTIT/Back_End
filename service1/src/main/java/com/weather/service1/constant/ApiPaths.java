package com.weather.service1.constant;

/**
 * Đường dẫn API của service1, dùng chung giữa controller và URL trả cho frontend (vd. URL style basemap trong
 * /api/v1/map/config) để hai nơi không lệch nhau khi đổi route.
 */
public final class ApiPaths {

    public static final String GEO = "/api/v1/geo";
    public static final String MAP = "/api/v1/map";
    public static final String MAP_BOUNDARIES = MAP + "/boundaries";
    public static final String MAP_WEATHER = MAP + "/weather";
    /** Giá trị mới nhất của một lớp tại các điểm lưới (bản đồ nhiệt), tương đối với {@link #MAP_WEATHER}. */
    public static final String MAP_WEATHER_GRID = "/grid";
    /** Các mốc giờ có dự báo lưới (thanh thời gian 48 giờ), tương đối với {@link #MAP_WEATHER}. */
    public static final String MAP_WEATHER_TIMES = "/times";
    /** Dự báo biển: danh sách điểm (giờ hiện tại), /{id}: chuỗi theo giờ + theo ngày của một điểm. */
    public static final String MAP_MARINE = MAP + "/marine";
    /** Điểm ngoài khơi (COAST) của một tỉnh ven biển, tương đối với {@link #MAP_MARINE}. */
    public static final String MAP_MARINE_NEAREST = "/nearest";
    /** Bão / áp thấp nhiệt đới (GDACS): danh sách, /{id}: một cơn bão. */
    public static final String MAP_STORMS = MAP + "/storms";
    /** Lũ sông (GloFAS): danh sách trạm, /{id}: lưu lượng theo ngày của một trạm. */
    public static final String MAP_FLOODS = MAP + "/floods";
    /** Style basemap đã vá, tương đối với {@link #MAP}. */
    public static final String MAP_STYLE = "/style.json";
    /** Cảnh báo 48 giờ tới (34 tỉnh; /{regionCode}: một tỉnh kèm mưa giờ đi làm). */
    public static final String MAP_ADVISORIES = MAP + "/advisories";
    /** Chất lượng không khí của một tỉnh (/{regionCode}: hiện tại + theo giờ, nguồn Open-Meteo Air Quality / CAMS). */
    public static final String MAP_AIR_QUALITY = MAP + "/air-quality";
    /** Địa điểm yêu thích của người dùng đăng nhập, tương đối với {@link #GEO}. */
    public static final String GEO_FAVORITES = "/favorites";
    /** Khung giờ đi làm / tan làm của người dùng, tương đối với {@link #GEO}. */
    public static final String GEO_FAVORITES_COMMUTE = GEO_FAVORITES + "/commute";

    /** Thông báo của người dùng đăng nhập (gateway bắt buộc token): danh sách, đếm chưa đọc, đánh dấu đọc, xóa, cài đặt, broadcast. */
    public static final String NOTIFICATIONS = "/api/v1/notifications";
    /** Các đường dẫn con, tương đối với {@link #NOTIFICATIONS}. */
    public static final String NOTIFICATIONS_UNREAD_COUNT = "/unread-count";
    public static final String NOTIFICATIONS_READ = "/{id}/read";
    public static final String NOTIFICATIONS_READ_ALL = "/read-all";
    public static final String NOTIFICATIONS_ITEM = "/{id}";
    public static final String NOTIFICATIONS_SETTINGS = "/settings";
    /** Thiết bị nhận thông báo đẩy (app mobile): POST đăng ký / làm mới, DELETE /devices/{token} bỏ (trước khi đăng xuất). */
    public static final String NOTIFICATIONS_DEVICES = "/devices";
    public static final String NOTIFICATIONS_DEVICE = "/devices/{token}";
    /** Thông báo hệ thống (chỉ ADMIN): gửi / danh sách đã gửi. */
    public static final String NOTIFICATIONS_BROADCAST = "/broadcast";
    public static final String NOTIFICATIONS_BROADCASTS = "/broadcasts";

    /** Tin thời tiết từ báo điện tử (public). */
    public static final String NEWS = "/api/v1/news";
    /** Bài báo thời tiết mới nhất, tương đối với {@link #NEWS}. */
    public static final String NEWS_WEATHER = "/weather";

    /** Tùy chọn cá nhân của người dùng đăng nhập (UC6.4: vị trí mặc định, đơn vị đo, ngôn ngữ, giao diện). */
    public static final String PREFERENCES = "/api/v1/preferences";

    /**
     * Job đồng bộ nội bộ (chỉ ADMIN, gọi service-to-service từ simulation-service; gateway KHÔNG định tuyến /internal/**):
     * GET danh sách job theo nguồn, POST {@link #INTERNAL_JOB_RUN} chạy ngay các job của một nguồn.
     */
    public static final String INTERNAL_JOBS = "/internal/jobs";
    /** Chạy ngay các job của một nguồn, tương đối với {@link #INTERNAL_JOBS}. */
    public static final String INTERNAL_JOB_RUN = "/{sourceCode}/run";

    /** Dự báo theo giờ của service2 (gọi qua Eureka bằng client/ForecastServiceClient). */
    public static final String SERVICE2_FORECAST_HOURLY = "/api/v1/forecast/hourly";

    private ApiPaths() {
    }
}
