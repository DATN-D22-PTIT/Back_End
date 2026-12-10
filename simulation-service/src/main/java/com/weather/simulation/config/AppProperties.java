package com.weather.simulation.config;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Cấu hình "app.*" của simulation-service (tham số mô phỏng, giới hạn, ai-engine, xuất dữ liệu, job đồng bộ, phân trang).
 * Giá trị mặc định dùng được khi không có config server; phải khớp application.yml của module và bản trên config-service.
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Simulation simulation = new Simulation();
    private AiEngine aiEngine = new AiEngine();
    private DataQuery data = new DataQuery();
    private Exports exports = new Exports();
    private Jobs jobs = new Jobs();
    private Paging paging = new Paging();

    @Data
    public static class Simulation {
        /** Tham số điều chỉnh được (thanh trượt ở FE dựng từ danh sách này, GET /simulation/params). */
        private List<Param> params = new ArrayList<>(List.of(
                new Param("temperature", "°C", "DELTA", -10, 10, 0.5, 0),
                new Param("humidity", "%", "DELTA", -30, 30, 1, 0),
                new Param("precipitation", "%", "PERCENT", -100, 200, 5, 0),
                new Param("windSpeed", "%", "PERCENT", -100, 200, 5, 0),
                new Param("pressure", "hPa", "DELTA", -20, 20, 0.5, 0),
                new Param("cloudCover", "%", "DELTA", -50, 50, 1, 0)));
        private Limits limits = new Limits();
        /** Độ mạnh khối khí cho phép khi mô phỏng một đợt thời tiết có thật (1 = như thật). */
        private EventStrength eventStrength = new EventStrength();
        /** Số giờ mặc định của GET /simulation/baseline khi không truyền hours. */
        private int defaultHours = 24;
        /** Số vùng tự vẽ (CUSTOM) tối đa trong một kịch bản. */
        private int maxCustomAreas = 10;
        /** Danh mục tỉnh (tên, tâm) được giữ trong bộ nhớ trong khoảng này. */
        private Duration regionCacheTtl = Duration.ofMinutes(10);
        private Executor executor = new Executor(2, 4, 20);
        /** Phiên QUEUED / RUNNING quá khoảng này (tính từ createdAt) bị coi là treo -> FAILED. */
        private Duration staleAfter = Duration.ofMinutes(30);
        /** Lịch quét phiên treo. */
        private String staleCheckCron = "0 */5 * * * *";
        private Baseline baseline = new Baseline();
    }

    /** Một tham số mô phỏng: DELTA = cộng thêm (đơn vị unit), PERCENT = đổi theo % giá trị gốc. */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Param {
        private String key;
        private String unit;
        private String kind;
        private double min;
        private double max;
        private double step;
        private double defaultValue;
    }

    @Data
    public static class EventStrength {
        private double min = 0;
        private double max = 1.5;
    }

    @Data
    public static class Limits {
        /** Số giờ mô phỏng tối đa của một kịch bản. */
        private int maxHours = 72;
        /** Thời điểm bắt đầu không sớm hơn hiện tại trừ số ngày này. */
        private int maxPastDays = 7;
        /** Thời điểm kết thúc không muộn hơn hiện tại cộng số ngày này. */
        private int maxFutureDays = 7;
        /** Số tỉnh tối đa trong một kịch bản / một lần lấy baseline. */
        private int maxRegions = 34;
    }

    /** Thread pool có giới hạn cho việc chạy nền (mô phỏng / xuất dữ liệu). */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Executor {
        private int corePoolSize;
        private int maxPoolSize;
        private int queueCapacity;
    }

    /** Nguồn baseline: lượt dự báo mới nhất trong hourly_forecasts của nguồn này, rồi forecast_archive, rồi quan trắc. */
    @Data
    public static class Baseline {
        private String forecastSourceType = "EXTERNAL_API";
        private String forecastSourceCode = "OPEN_METEO";
        /** Số giờ dự báo tối đa của một bản forecast_archive (giới hạn khoảng tìm bản lưu phủ giờ cần lấy). */
        private int archiveMaxLeadHours = 72;
    }

    /** ai-engine (Python FastAPI, không đăng ký Eureka). */
    @Data
    public static class AiEngine {
        private String baseUrl = "http://localhost:8090";
        /** Khóa gửi trong header X-Api-Key (rỗng = không gửi; chỉ cần khi engine đặt AI_ENGINE_API_KEY). */
        private String apiKey = "";
        private Duration connectTimeout = Duration.ofSeconds(2);
        /** Thời gian chờ tối đa của POST /v1/simulate. */
        private Duration readTimeout = Duration.ofSeconds(120);
        /** Thời gian chờ của GET /health (ngắn để kiểm tra sẵn sàng không làm chậm request). */
        private Duration healthTimeout = Duration.ofSeconds(2);
        /** Kết quả GET /health được dùng lại trong khoảng này. */
        private Duration healthCacheTtl = Duration.ofSeconds(15);
        /** Số lần thử lại khi lỗi kết nối (không thử lại khi engine đã trả lời lỗi). */
        private int retries = 1;
        private Duration retryBackoff = Duration.ofSeconds(1);
    }

    /** Tra cứu dữ liệu (Module 5). */
    @Data
    public static class DataQuery {
        /** Khoảng thời gian tối đa của một lần tra cứu quan trắc (ngày). */
        private int observationMaxRangeDays = 31;
        /** Khoảng mặc định khi không truyền from (tính lùi từ to). */
        private Duration observationDefaultRange = Duration.ofDays(1);
    }

    @Data
    public static class Exports {
        private String dir = System.getProperty("user.home") + "/weathertwin/exports";
        /** File quá hạn này (tính từ lúc xong) bị xóa, job chuyển EXPIRED. */
        private Duration retention = Duration.ofDays(7);
        /** Số dòng dữ liệu tối đa của một file (vượt thì cắt, đánh dấu truncated). */
        private int maxRows = 200_000;
        /** Khoảng thời gian tối đa của một lần xuất quan trắc / dữ liệu thu thập (ngày). */
        private int maxRangeDays = 366;
        /** Khoảng mặc định khi không truyền from (tính lùi từ to). */
        private Duration defaultRange = Duration.ofDays(7);
        /** Múi giờ hiển thị thời gian trong file Excel. */
        private String timezone = "Asia/Ho_Chi_Minh";
        /** Số dòng SXSSF giữ trong bộ nhớ (các dòng cũ hơn ghi ra file tạm). */
        private int rowWindowSize = 500;
        private Executor executor = new Executor(1, 2, 20);
        /** Lịch dọn file hết hạn. */
        private String cleanupCron = "0 0 * * * *";
        /** Job PENDING / RUNNING quá khoảng này bị coi là treo -> FAILED. */
        private Duration staleAfter = Duration.ofMinutes(30);
    }

    /** Đồng bộ thủ công nguồn dữ liệu: gọi endpoint nội bộ của service sở hữu job (qua Eureka). */
    @Data
    public static class Jobs {
        /** Nguồn có job đồng bộ và service sở hữu (serviceId Eureka). Nguồn không có ở đây: syncSupported = false. */
        private List<JobOwner> owners = new ArrayList<>(List.of(
                new JobOwner("OPEN_METEO", "service1"),
                new JobOwner("OPEN_METEO_MARINE", "service1"),
                new JobOwner("OPEN_METEO_FLOOD", "service1"),
                new JobOwner("GDACS", "service1"),
                new JobOwner("OPEN_METEO_ARCHIVE", "service2")));
        /** Đường dẫn chạy job: {base-path}/{sourceCode}/run. */
        private String basePath = "/internal/jobs";
        private Duration connectTimeout = Duration.ofSeconds(3);
        private Duration readTimeout = Duration.ofSeconds(10);
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class JobOwner {
        private String sourceCode;
        private String service;
    }

    @Data
    public static class Paging {
        private int defaultSize = 20;
        private int maxSize = 100;
    }
}
