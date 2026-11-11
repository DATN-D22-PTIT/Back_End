package com.weather.simulation.constant;

import java.util.Set;

/** Giá trị hợp lệ của Module 5 (nguồn dữ liệu, model AI, dữ liệu thu thập, xuất dữ liệu) - khớp validator weather_db. */
public final class DataConstants {

    public static final String SOURCE_ACTIVE = "ACTIVE";
    public static final String SOURCE_INACTIVE = "INACTIVE";
    /** Trạng thái quản trị viên được đặt qua PUT /sources/{code}/status (ERROR do job ghi). */
    public static final Set<String> SOURCE_SETTABLE_STATUSES = Set.of(SOURCE_ACTIVE, SOURCE_INACTIVE);
    public static final String SOURCE_TYPE_REGEX = "EXTERNAL_API|SENSOR|SATELLITE|RADAR|MANUAL";
    public static final String CONNECTION_METHOD_REGEX = "REST|FTP|FILE_UPLOAD|STREAM|MANUAL";
    /** Mã nguồn: chữ hoa, số, gạch dưới. */
    public static final String SOURCE_CODE_REGEX = "^[A-Z0-9_]+$";

    public static final String MODEL_DRAFT = "DRAFT";
    public static final String MODEL_TESTING = "TESTING";
    public static final String MODEL_DEPLOYED = "DEPLOYED";
    public static final String MODEL_RETIRED = "RETIRED";
    /** Hệ thống chỉ dùng model AI để mô phỏng (không có dự báo bằng AI). */
    public static final String MODEL_PURPOSE_REGEX = "SIMULATION";
    public static final String PURPOSE_SIMULATION = "SIMULATION";
    /** Trạng thái quản trị viên được đặt qua PUT /models/{id}/status. */
    public static final Set<String> MODEL_SETTABLE_STATUSES = Set.of(MODEL_TESTING, MODEL_DEPLOYED, MODEL_RETIRED);
    /** Chỉ model ở trạng thái này mới được xóa. */
    public static final Set<String> MODEL_DELETABLE_STATUSES = Set.of(MODEL_DRAFT, MODEL_RETIRED);

    public static final String INGESTION_FAILED = "FAILED";

    public static final String EXPORT_PENDING = "PENDING";
    public static final String EXPORT_RUNNING = "RUNNING";
    public static final String EXPORT_COMPLETED = "COMPLETED";
    public static final String EXPORT_FAILED = "FAILED";
    public static final String EXPORT_EXPIRED = "EXPIRED";
    public static final String EXPORT_FORMAT_XLSX = "XLSX";
    public static final String DATASET_OBSERVATIONS = "OBSERVATIONS";
    public static final String DATASET_INGESTIONS = "INGESTIONS";
    public static final String DATASET_SIMULATION_RESULTS = "SIMULATION_RESULTS";
    public static final String DATASET_REGEX = "OBSERVATIONS|INGESTIONS|SIMULATION_RESULTS";
    public static final String XLSX_CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    /** Tên file tải về: weathertwin-&lt;dataset&gt;-&lt;yyyyMMdd-HHmm&gt;.xlsx. */
    public static final String EXPORT_FILE_PREFIX = "weathertwin-";
    public static final String EXPORT_FILE_TIME_PATTERN = "yyyyMMdd-HHmm";
    public static final String EXPORT_FILE_EXTENSION = ".xlsx";
    /** Định dạng ô ngày giờ trong Excel. */
    public static final String EXCEL_DATE_FORMAT = "yyyy-mm-dd hh:mm";
    /** Độ rộng cột Excel (đơn vị 1/256 ký tự). */
    public static final int EXCEL_COLUMN_WIDTH = 18 * 256;

    private DataConstants() {
    }
}
