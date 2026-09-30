/* =====================================================================
   WEATHER FORECAST - DATABASE NGHIỆP VỤ (weather_db)
   SQL Server 2019+  |  Chạy sau 01_create_weather_auth_db.sql:
     sqlcmd -S localhost -E -C -i 02_create_weather_db.sql

   Quy ước chung:
   - Tên bảng/cột snake_case tiếng Anh.
   - Thời gian: DATETIMEOFFSET (UTC). Ngày: DATE (theo giờ Việt Nam).
   - JSON: NVARCHAR(MAX) + CHECK ISJSON (SQL Server không có kiểu jsonb).
   - Không gian: GEOMETRY, SRID 4326 (kinh độ/vĩ độ WGS84).
   - Cột *_user_id / created_by / run_by / requested_by tham chiếu
     weather_auth_db.dbo.users(id). SQL Server không hỗ trợ khóa ngoại
     giữa 2 database nên đây là tham chiếu logic, kiểm tra ở tầng service.
   - Mọi bảng thời tiết tham chiếu vùng qua region_id (khóa thay thế) thay vì
     mã tỉnh, vì sau sáp nhập 2025 mã tỉnh bị dùng lại
     (vd. mã 24: Bắc Giang cũ, Bắc Ninh mới).
   ===================================================================== */

-- Bắt buộc cho filtered index / spatial index (sqlcmd mặc định tắt QUOTED_IDENTIFIER).
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF DB_ID(N'weather_db') IS NULL
BEGIN
    -- CI_AI: không phân biệt hoa thường và dấu thanh ("khanh hoa" khớp "Khánh Hòa").
    -- Tìm hoàn toàn không dấu ("ha noi") dùng cột search_name.
    CREATE DATABASE weather_db COLLATE Vietnamese_100_CI_AI_SC;
END
GO

USE weather_db;
GO

IF OBJECT_ID(N'dbo.administrative_boundaries', N'U') IS NOT NULL
BEGIN
    RAISERROR(N'Các bảng đã tồn tại trong weather_db. Dừng để tránh ghi đè dữ liệu.', 16, 1);
    SET NOEXEC ON;
END
GO

/* =====================================================================
   1. KHÔNG GIAN: đơn vị hành chính, vùng khí tượng
   ===================================================================== */

/* administrative_boundaries (ERD: AdministrativeBoundary)
   - Thêm effective_from / effective_to để giữ được cả 63 tỉnh cũ và 34 tỉnh mới.
   - Từ 01/07/2025 chỉ còn 2 cấp: PROVINCE (tỉnh/thành) và COMMUNE (xã/phường/đặc khu). */
CREATE TABLE dbo.administrative_boundaries (
    id              INT IDENTITY(1,1)   NOT NULL,
    code            VARCHAR(10)         NOT NULL,        -- mã theo danh mục hành chính (vd. '01')
    name            NVARCHAR(150)       NOT NULL,
    -- Tên bỏ dấu, chữ thường ("ha noi", "da nang") để tìm kiếm không dấu.
    -- Collation tiếng Việt chỉ bỏ qua dấu thanh, vẫn coi ô/ơ/ư/ă/â/đ là chữ riêng.
    search_name     VARCHAR(150)        NOT NULL,
    level           VARCHAR(10)         NOT NULL,
    unit_type       NVARCHAR(30)        NOT NULL,        -- Tỉnh / Thành phố / Xã / Phường / Đặc khu
    parent_id       INT                 NULL,
    geometry        GEOMETRY            NULL,
    centroid_lat    DECIMAL(9,6)        NULL,
    centroid_lon    DECIMAL(9,6)        NULL,
    area_km2        DECIMAL(12,2)       NULL,
    population      INT                 NULL,
    headquarters    NVARCHAR(255)       NULL,            -- trụ sở hành chính
    effective_from  DATE                NOT NULL,
    effective_to    DATE                NULL,            -- NULL = đang có hiệu lực
    created_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_ab_created_at DEFAULT (SYSUTCDATETIME()),
    updated_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_ab_updated_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_administrative_boundaries PRIMARY KEY (id),
    CONSTRAINT uk_ab_code_effective UNIQUE (code, effective_from),
    CONSTRAINT ck_ab_level CHECK (level IN ('PROVINCE', 'COMMUNE')),
    CONSTRAINT ck_ab_effective CHECK (effective_to IS NULL OR effective_to >= effective_from),
    CONSTRAINT ck_ab_parent CHECK ((level = 'PROVINCE' AND parent_id IS NULL) OR level = 'COMMUNE'),
    CONSTRAINT ck_ab_geometry_srid CHECK (geometry IS NULL OR geometry.STSrid = 4326),
    CONSTRAINT fk_ab_parent FOREIGN KEY (parent_id) REFERENCES dbo.administrative_boundaries(id)
);
-- Mỗi mã chỉ có 1 bản đang hiệu lực.
CREATE UNIQUE INDEX ux_ab_code_current ON dbo.administrative_boundaries(code) WHERE effective_to IS NULL;
CREATE INDEX ix_ab_parent ON dbo.administrative_boundaries(parent_id);
CREATE INDEX ix_ab_search_name ON dbo.administrative_boundaries(search_name) WHERE effective_to IS NULL;
CREATE INDEX ix_ab_level_current ON dbo.administrative_boundaries(level) INCLUDE (code, name) WHERE effective_to IS NULL;
GO

/* boundary_merge_mappings (bổ sung): tỉnh cũ -> tỉnh mới sau sáp nhập,
   dùng để nối dữ liệu lịch sử trước 01/07/2025 với đơn vị hiện hành. */
CREATE TABLE dbo.boundary_merge_mappings (
    old_region_id   INT                 NOT NULL,
    new_region_id   INT                 NOT NULL,
    merged_on       DATE                NOT NULL,
    legal_basis     NVARCHAR(255)       NULL,            -- vd. Nghị quyết 202/2025/QH15
    CONSTRAINT pk_boundary_merge_mappings PRIMARY KEY (old_region_id, new_region_id),
    CONSTRAINT ck_bmm_not_self CHECK (old_region_id <> new_region_id),
    CONSTRAINT fk_bmm_old FOREIGN KEY (old_region_id) REFERENCES dbo.administrative_boundaries(id),
    CONSTRAINT fk_bmm_new FOREIGN KEY (new_region_id) REFERENCES dbo.administrative_boundaries(id)
);
CREATE INDEX ix_bmm_new ON dbo.boundary_merge_mappings(new_region_id);
GO

/* meteorological_zones (ERD: MeteorologicalZone) */
CREATE TABLE dbo.meteorological_zones (
    zone_code       VARCHAR(20)         NOT NULL,
    name            NVARCHAR(150)       NOT NULL,
    geometry        GEOMETRY            NULL,
    description     NVARCHAR(1000)      NULL,
    created_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_mz_created_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_meteorological_zones PRIMARY KEY (zone_code),
    CONSTRAINT ck_mz_geometry_srid CHECK (geometry IS NULL OR geometry.STSrid = 4326)
);
GO

/* boundary_zone_mappings (ERD: BoundaryZoneMapping) - bảng trung gian N-N.
   Thêm overlap_ratio: tỷ lệ diện tích đơn vị hành chính nằm trong vùng khí tượng. */
CREATE TABLE dbo.boundary_zone_mappings (
    region_id       INT                 NOT NULL,
    zone_code       VARCHAR(20)         NOT NULL,
    overlap_ratio   DECIMAL(5,4)        NULL,
    CONSTRAINT pk_boundary_zone_mappings PRIMARY KEY (region_id, zone_code),
    CONSTRAINT ck_bzm_overlap CHECK (overlap_ratio IS NULL OR overlap_ratio BETWEEN 0 AND 1),
    CONSTRAINT fk_bzm_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id) ON DELETE CASCADE,
    CONSTRAINT fk_bzm_zone FOREIGN KEY (zone_code) REFERENCES dbo.meteorological_zones(zone_code) ON DELETE CASCADE
);
CREATE INDEX ix_bzm_zone ON dbo.boundary_zone_mappings(zone_code);
GO

/* =====================================================================
   2. NGUỒN DỮ LIỆU & MODEL AI
   ===================================================================== */

/* weather_data_sources (ERD: WeatherDataSource) */
CREATE TABLE dbo.weather_data_sources (
    id                  INT IDENTITY(1,1)   NOT NULL,
    code                VARCHAR(50)         NOT NULL,    -- vd. OPEN_METEO
    name                NVARCHAR(150)       NOT NULL,
    type                VARCHAR(20)         NOT NULL,
    connection_method   VARCHAR(20)         NOT NULL,
    endpoint_url        VARCHAR(1000)       NULL,
    coverage_area       NVARCHAR(255)       NULL,
    config              NVARCHAR(MAX)       NULL,        -- JSON cấu hình, KHÔNG lưu API key/mật khẩu
    status              VARCHAR(20)         NOT NULL CONSTRAINT df_wds_status DEFAULT ('ACTIVE'),
    last_sync_at        DATETIMEOFFSET(3)   NULL,
    created_at          DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_wds_created_at DEFAULT (SYSUTCDATETIME()),
    updated_at          DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_wds_updated_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_weather_data_sources PRIMARY KEY (id),
    CONSTRAINT uk_wds_code UNIQUE (code),
    CONSTRAINT ck_wds_type CHECK (type IN ('EXTERNAL_API', 'SENSOR', 'SATELLITE', 'RADAR', 'MANUAL')),
    CONSTRAINT ck_wds_connection CHECK (connection_method IN ('REST', 'FTP', 'FILE_UPLOAD', 'STREAM', 'MANUAL')),
    CONSTRAINT ck_wds_status CHECK (status IN ('ACTIVE', 'INACTIVE', 'ERROR')),
    CONSTRAINT ck_wds_config_json CHECK (ISJSON(config) = 1)
);
GO

/* ai_model_versions (ERD: AIModelVersion) - thêm version, metrics, artifact_path */
CREATE TABLE dbo.ai_model_versions (
    id              INT IDENTITY(1,1)   NOT NULL,
    name            NVARCHAR(150)       NOT NULL,
    version         VARCHAR(30)         NOT NULL,
    purpose         VARCHAR(20)         NOT NULL,
    status          VARCHAR(20)         NOT NULL CONSTRAINT df_amv_status DEFAULT ('DRAFT'),
    metrics         NVARCHAR(MAX)       NULL,            -- JSON: MAE, RMSE... khi đánh giá
    artifact_path   VARCHAR(1000)       NULL,            -- nơi lưu file model
    changelog       NVARCHAR(MAX)       NULL,
    deployed_at     DATETIMEOFFSET(3)   NULL,
    created_by      BIGINT              NULL,            -- -> weather_auth_db.users
    created_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_amv_created_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_ai_model_versions PRIMARY KEY (id),
    CONSTRAINT uk_amv_name_version UNIQUE (name, version),
    CONSTRAINT ck_amv_purpose CHECK (purpose IN ('FORECAST', 'SIMULATION', 'NOWCAST')),
    CONSTRAINT ck_amv_status CHECK (status IN ('DRAFT', 'TRAINING', 'TESTING', 'DEPLOYED', 'RETIRED')),
    CONSTRAINT ck_amv_deployed CHECK (status <> 'DEPLOYED' OR deployed_at IS NOT NULL),
    CONSTRAINT ck_amv_metrics_json CHECK (ISJSON(metrics) = 1)
);
GO

/* raw_weather_ingestions (ERD: RawWeatherIngestion)
   Tách dataPathOrContent thành data_path (file/ảnh) và content (văn bản/JSON). */
CREATE TABLE dbo.raw_weather_ingestions (
    id              BIGINT IDENTITY(1,1) NOT NULL,
    data_source_id  INT                 NOT NULL,
    data_type       VARCHAR(20)         NOT NULL,
    collected_at    DATETIMEOFFSET(3)   NOT NULL,
    region_id       INT                 NULL,
    status          VARCHAR(20)         NOT NULL CONSTRAINT df_rwi_status DEFAULT ('PENDING'),
    data_path       VARCHAR(1000)       NULL,
    content         NVARCHAR(MAX)       NULL,
    error_message   NVARCHAR(2000)      NULL,
    processed_at    DATETIMEOFFSET(3)   NULL,
    created_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_rwi_created_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_raw_weather_ingestions PRIMARY KEY (id),
    CONSTRAINT ck_rwi_data_type CHECK (data_type IN ('TABLE', 'TEXT', 'JSON', 'IMAGE', 'FILE')),
    CONSTRAINT ck_rwi_status CHECK (status IN ('PENDING', 'PROCESSING', 'PROCESSED', 'FAILED')),
    CONSTRAINT ck_rwi_payload CHECK (data_path IS NOT NULL OR content IS NOT NULL),
    CONSTRAINT fk_rwi_source FOREIGN KEY (data_source_id) REFERENCES dbo.weather_data_sources(id),
    CONSTRAINT fk_rwi_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id)
);
CREATE INDEX ix_rwi_source_time ON dbo.raw_weather_ingestions(data_source_id, collected_at DESC);
CREATE INDEX ix_rwi_region_time ON dbo.raw_weather_ingestions(region_id, collected_at DESC) WHERE region_id IS NOT NULL;
CREATE INDEX ix_rwi_status ON dbo.raw_weather_ingestions(status) WHERE status IN ('PENDING', 'FAILED');
GO

/* =====================================================================
   3. DỮ LIỆU THỜI TIẾT
   metrics JSON thống nhất, ví dụ:
   {"temp":29.5,"feelsLike":32,"humidity":72,"windSpeed":12,"windDir":90,
    "pressure":1008,"rainChance":40,"precipitation":1.2,"uv":7,"weatherCode":61}
   ===================================================================== */

/* weather_layer_configs (ERD: WeatherLayerConfig) */
CREATE TABLE dbo.weather_layer_configs (
    layer_type      VARCHAR(30)         NOT NULL,        -- temp, rain, wind, humidity, cloud
    display_name    NVARCHAR(100)       NOT NULL,
    metric_field    VARCHAR(50)         NOT NULL,        -- khóa trong metrics JSON
    unit            NVARCHAR(20)        NOT NULL,
    color_scale     NVARCHAR(MAX)       NOT NULL,        -- JSON mảng mã màu
    thresholds      NVARCHAR(MAX)       NOT NULL,        -- JSON mảng ngưỡng
    is_active       BIT                 NOT NULL CONSTRAINT df_wlc_active DEFAULT (1),
    sort_order      INT                 NOT NULL CONSTRAINT df_wlc_sort DEFAULT (0),
    updated_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_wlc_updated_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_weather_layer_configs PRIMARY KEY (layer_type),
    CONSTRAINT ck_wlc_color_json CHECK (ISJSON(color_scale) = 1),
    CONSTRAINT ck_wlc_thresholds_json CHECK (ISJSON(thresholds) = 1)
);
GO

/* region_weather_current (ERD: RegionWeatherCurrent)
   Chỉ giữ bản MỚI NHẤT mỗi vùng (PK = region_id) để hiển thị bản đồ nhanh.
   Lịch sử đo được lưu ở observed_weather_history. */
CREATE TABLE dbo.region_weather_current (
    region_id       INT                 NOT NULL,
    observed_at     DATETIMEOFFSET(3)   NOT NULL,
    metrics_data    NVARCHAR(MAX)       NOT NULL,
    source_type     VARCHAR(20)         NOT NULL,
    data_source_id  INT                 NULL,
    updated_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_rwc_updated_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_region_weather_current PRIMARY KEY (region_id),
    CONSTRAINT ck_rwc_source_type CHECK (source_type IN ('API', 'SENSOR', 'MANUAL')),
    CONSTRAINT ck_rwc_metrics_json CHECK (ISJSON(metrics_data) = 1),
    CONSTRAINT fk_rwc_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id),
    CONSTRAINT fk_rwc_source FOREIGN KEY (data_source_id) REFERENCES dbo.weather_data_sources(id)
);
GO

/* grid_points (bổ sung): tách điểm lưới khỏi dữ liệu theo thời gian. */
CREATE TABLE dbo.grid_points (
    id              BIGINT IDENTITY(1,1) NOT NULL,
    lat             DECIMAL(9,6)        NOT NULL,
    lon             DECIMAL(9,6)        NOT NULL,
    location        AS geometry::Point(CAST(lon AS FLOAT), CAST(lat AS FLOAT), 4326) PERSISTED,
    region_id       INT                 NULL,            -- vùng chứa điểm (nếu có)
    CONSTRAINT pk_grid_points PRIMARY KEY (id),
    CONSTRAINT uk_grid_points_latlon UNIQUE (lat, lon),
    CONSTRAINT ck_grid_points_lat CHECK (lat BETWEEN -90 AND 90),
    CONSTRAINT ck_grid_points_lon CHECK (lon BETWEEN -180 AND 180),
    CONSTRAINT fk_grid_points_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id)
);
GO

/* weather_grid_data (ERD: WeatherGridData) - PK (điểm, thời điểm) thay vì chỉ gridPointId. */
CREATE TABLE dbo.weather_grid_data (
    grid_point_id   BIGINT              NOT NULL,
    observed_at     DATETIMEOFFSET(3)   NOT NULL,
    metrics_data    NVARCHAR(MAX)       NOT NULL,
    data_source_id  INT                 NULL,
    CONSTRAINT pk_weather_grid_data PRIMARY KEY (grid_point_id, observed_at),
    CONSTRAINT ck_wgd_metrics_json CHECK (ISJSON(metrics_data) = 1),
    CONSTRAINT fk_wgd_point FOREIGN KEY (grid_point_id) REFERENCES dbo.grid_points(id) ON DELETE CASCADE,
    CONSTRAINT fk_wgd_source FOREIGN KEY (data_source_id) REFERENCES dbo.weather_data_sources(id)
);
CREATE INDEX ix_wgd_time ON dbo.weather_grid_data(observed_at);
GO

/* hourly_forecasts (ERD: HourlyForecast)
   - Thêm issued_at: thời điểm phát hành bản dự báo. Cùng 1 giờ được dự báo nhiều lần.
   - Nguồn: AI_MODEL bắt buộc có model_version_id, EXTERNAL_API bắt buộc có data_source_id. */
CREATE TABLE dbo.hourly_forecasts (
    id                  BIGINT IDENTITY(1,1) NOT NULL,
    region_id           INT                 NOT NULL,
    forecast_time       DATETIMEOFFSET(3)   NOT NULL,    -- giờ được dự báo
    issued_at           DATETIMEOFFSET(3)   NOT NULL,    -- lúc bản dự báo được tạo
    forecast_metrics    NVARCHAR(MAX)       NOT NULL,
    source_type         VARCHAR(20)         NOT NULL,
    model_version_id    INT                 NULL,
    data_source_id      INT                 NULL,
    created_at          DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_hf_created_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_hourly_forecasts PRIMARY KEY (id),
    CONSTRAINT ck_hf_source_type CHECK (source_type IN ('AI_MODEL', 'EXTERNAL_API')),
    CONSTRAINT ck_hf_source_ref CHECK (
        (source_type = 'AI_MODEL' AND model_version_id IS NOT NULL) OR
        (source_type = 'EXTERNAL_API' AND data_source_id IS NOT NULL)),
    CONSTRAINT ck_hf_metrics_json CHECK (ISJSON(forecast_metrics) = 1),
    CONSTRAINT fk_hf_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id),
    CONSTRAINT fk_hf_model FOREIGN KEY (model_version_id) REFERENCES dbo.ai_model_versions(id),
    CONSTRAINT fk_hf_source FOREIGN KEY (data_source_id) REFERENCES dbo.weather_data_sources(id)
);
-- Không trùng 1 bản dự báo của cùng nguồn/model, cùng giờ, cùng lần phát hành.
CREATE UNIQUE INDEX ux_hf_forecast ON dbo.hourly_forecasts(region_id, forecast_time, issued_at, source_type, model_version_id, data_source_id);
-- Tra cứu bản dự báo mới nhất theo vùng + khoảng thời gian.
CREATE INDEX ix_hf_region_time ON dbo.hourly_forecasts(region_id, forecast_time, issued_at DESC) INCLUDE (source_type);
GO

/* daily_forecasts (ERD: DailyForecast) - cấu trúc giống hourly_forecasts. */
CREATE TABLE dbo.daily_forecasts (
    id                  BIGINT IDENTITY(1,1) NOT NULL,
    region_id           INT                 NOT NULL,
    forecast_date       DATE                NOT NULL,
    issued_at           DATETIMEOFFSET(3)   NOT NULL,
    forecast_metrics    NVARCHAR(MAX)       NOT NULL,    -- {"tempMin":..,"tempMax":..,"rainChance":..}
    source_type         VARCHAR(20)         NOT NULL,
    model_version_id    INT                 NULL,
    data_source_id      INT                 NULL,
    created_at          DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_df_created_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_daily_forecasts PRIMARY KEY (id),
    CONSTRAINT ck_df_source_type CHECK (source_type IN ('AI_MODEL', 'EXTERNAL_API')),
    CONSTRAINT ck_df_source_ref CHECK (
        (source_type = 'AI_MODEL' AND model_version_id IS NOT NULL) OR
        (source_type = 'EXTERNAL_API' AND data_source_id IS NOT NULL)),
    CONSTRAINT ck_df_metrics_json CHECK (ISJSON(forecast_metrics) = 1),
    CONSTRAINT fk_df_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id),
    CONSTRAINT fk_df_model FOREIGN KEY (model_version_id) REFERENCES dbo.ai_model_versions(id),
    CONSTRAINT fk_df_source FOREIGN KEY (data_source_id) REFERENCES dbo.weather_data_sources(id)
);
CREATE UNIQUE INDEX ux_df_forecast ON dbo.daily_forecasts(region_id, forecast_date, issued_at, source_type, model_version_id, data_source_id);
CREATE INDEX ix_df_region_date ON dbo.daily_forecasts(region_id, forecast_date, issued_at DESC) INCLUDE (source_type);
GO

/* observed_weather_history (ERD: ObservedWeatherHistory)
   Thêm granularity để lưu cả số liệu theo giờ (đánh giá model/mô phỏng) và theo ngày. */
CREATE TABLE dbo.observed_weather_history (
    id              BIGINT IDENTITY(1,1) NOT NULL,
    region_id       INT                 NOT NULL,
    granularity     VARCHAR(10)         NOT NULL,
    observed_at     DATETIMEOFFSET(3)   NOT NULL,        -- DAILY: 00:00 giờ VN của ngày đó
    actual_metrics  NVARCHAR(MAX)       NOT NULL,
    data_source_id  INT                 NOT NULL,
    created_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_owh_created_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_observed_weather_history PRIMARY KEY (id),
    CONSTRAINT uk_owh UNIQUE (region_id, granularity, observed_at, data_source_id),
    CONSTRAINT ck_owh_granularity CHECK (granularity IN ('HOURLY', 'DAILY')),
    CONSTRAINT ck_owh_metrics_json CHECK (ISJSON(actual_metrics) = 1),
    CONSTRAINT fk_owh_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id),
    CONSTRAINT fk_owh_source FOREIGN KEY (data_source_id) REFERENCES dbo.weather_data_sources(id)
);
GO

/* =====================================================================
   4. MÔ PHỎNG "WHAT-IF"
   ===================================================================== */

/* simulation_scenarios (ERD: SimulationScenario)
   targetArea (string mơ hồ) tách thành target_zone_code / target_region_id;
   vùng vẽ tay nằm ở custom_drawn_areas. */
CREATE TABLE dbo.simulation_scenarios (
    id                  BIGINT IDENTITY(1,1) NOT NULL,
    name                NVARCHAR(200)       NOT NULL,
    description         NVARCHAR(2000)      NULL,
    created_by          BIGINT              NOT NULL,    -- -> weather_auth_db.users
    target_zone_code    VARCHAR(20)         NULL,
    target_region_id    INT                 NULL,
    adjusted_params     NVARCHAR(MAX)       NOT NULL,    -- JSON thông số giả định
    baseline            NVARCHAR(MAX)       NULL,        -- JSON trạng thái gốc
    status              VARCHAR(20)         NOT NULL CONSTRAINT df_ss_status DEFAULT ('DRAFT'),
    created_at          DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_ss_created_at DEFAULT (SYSUTCDATETIME()),
    updated_at          DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_ss_updated_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_simulation_scenarios PRIMARY KEY (id),
    CONSTRAINT ck_ss_status CHECK (status IN ('DRAFT', 'READY', 'ARCHIVED')),
    CONSTRAINT ck_ss_params_json CHECK (ISJSON(adjusted_params) = 1),
    CONSTRAINT ck_ss_baseline_json CHECK (ISJSON(baseline) = 1),
    CONSTRAINT fk_ss_zone FOREIGN KEY (target_zone_code) REFERENCES dbo.meteorological_zones(zone_code),
    CONSTRAINT fk_ss_region FOREIGN KEY (target_region_id) REFERENCES dbo.administrative_boundaries(id)
);
CREATE INDEX ix_ss_created_by ON dbo.simulation_scenarios(created_by, created_at DESC);
GO

/* custom_drawn_areas (ERD: CustomDrawnArea) - thêm adjusted_params riêng cho từng vùng vẽ (UC3.6). */
CREATE TABLE dbo.custom_drawn_areas (
    id                      BIGINT IDENTITY(1,1) NOT NULL,
    scenario_id             BIGINT              NOT NULL,
    name                    NVARCHAR(150)       NULL,
    polygon_geometry        GEOMETRY            NOT NULL,
    affected_region_ids     NVARCHAR(MAX)       NULL,    -- JSON mảng region_id (tính sẵn bằng truy vấn không gian)
    adjusted_params         NVARCHAR(MAX)       NULL,
    created_at              DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_cda_created_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_custom_drawn_areas PRIMARY KEY (id),
    CONSTRAINT ck_cda_srid CHECK (polygon_geometry.STSrid = 4326),
    CONSTRAINT ck_cda_regions_json CHECK (ISJSON(affected_region_ids) = 1),
    CONSTRAINT ck_cda_params_json CHECK (ISJSON(adjusted_params) = 1),
    CONSTRAINT fk_cda_scenario FOREIGN KEY (scenario_id) REFERENCES dbo.simulation_scenarios(id) ON DELETE CASCADE
);
CREATE INDEX ix_cda_scenario ON dbo.custom_drawn_areas(scenario_id);
GO

/* simulation_sessions (ERD: SimulationSession) - thêm started_at, finished_at, error_message */
CREATE TABLE dbo.simulation_sessions (
    id                  BIGINT IDENTITY(1,1) NOT NULL,
    scenario_id         BIGINT              NOT NULL,
    run_by              BIGINT              NOT NULL,    -- -> weather_auth_db.users
    model_version_id    INT                 NOT NULL,
    status              VARCHAR(20)         NOT NULL CONSTRAINT df_sess_status DEFAULT ('QUEUED'),
    forecast_hours      INT                 NOT NULL CONSTRAINT df_sess_hours DEFAULT (72),
    note                NVARCHAR(1000)      NULL,
    error_message       NVARCHAR(2000)      NULL,
    created_at          DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_sess_created_at DEFAULT (SYSUTCDATETIME()),
    started_at          DATETIMEOFFSET(3)   NULL,
    finished_at         DATETIMEOFFSET(3)   NULL,
    CONSTRAINT pk_simulation_sessions PRIMARY KEY (id),
    CONSTRAINT ck_sess_status CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_sess_hours CHECK (forecast_hours BETWEEN 1 AND 240),
    CONSTRAINT ck_sess_times CHECK (finished_at IS NULL OR started_at IS NULL OR finished_at >= started_at),
    CONSTRAINT fk_sess_scenario FOREIGN KEY (scenario_id) REFERENCES dbo.simulation_scenarios(id) ON DELETE CASCADE,
    CONSTRAINT fk_sess_model FOREIGN KEY (model_version_id) REFERENCES dbo.ai_model_versions(id)
);
CREATE INDEX ix_sess_scenario ON dbo.simulation_sessions(scenario_id, created_at DESC);
CREATE INDEX ix_sess_run_by ON dbo.simulation_sessions(run_by, created_at DESC);
GO

/* simulation_results (ERD: SimulationResult) */
CREATE TABLE dbo.simulation_results (
    id                  BIGINT IDENTITY(1,1) NOT NULL,
    session_id          BIGINT              NOT NULL,
    region_id           INT                 NOT NULL,
    forecast_hour       DATETIMEOFFSET(3)   NOT NULL,
    predicted_metrics   NVARCHAR(MAX)       NOT NULL,
    CONSTRAINT pk_simulation_results PRIMARY KEY (id),
    CONSTRAINT uk_sr UNIQUE (session_id, forecast_hour, region_id),
    CONSTRAINT ck_sr_metrics_json CHECK (ISJSON(predicted_metrics) = 1),
    CONSTRAINT fk_sr_session FOREIGN KEY (session_id) REFERENCES dbo.simulation_sessions(id) ON DELETE CASCADE,
    CONSTRAINT fk_sr_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id)
);
GO

/* simulation_evaluations (ERD: SimulationEvaluation)
   Thêm region_id (đánh giá cho vùng nào); error là cột tính toán. */
CREATE TABLE dbo.simulation_evaluations (
    id                  BIGINT IDENTITY(1,1) NOT NULL,
    session_id          BIGINT              NOT NULL,
    region_id           INT                 NOT NULL,
    eval_time           DATETIMEOFFSET(3)   NOT NULL,
    metric_type         VARCHAR(30)         NOT NULL,    -- temp, humidity, rainChance...
    predicted_value     FLOAT               NOT NULL,
    actual_value        FLOAT               NOT NULL,
    error               AS (predicted_value - actual_value) PERSISTED,
    CONSTRAINT pk_simulation_evaluations PRIMARY KEY (id),
    CONSTRAINT uk_se UNIQUE (session_id, region_id, eval_time, metric_type),
    CONSTRAINT fk_se_session FOREIGN KEY (session_id) REFERENCES dbo.simulation_sessions(id) ON DELETE CASCADE,
    CONSTRAINT fk_se_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id)
);
GO

/* =====================================================================
   5. XUẤT DỮ LIỆU
   ===================================================================== */

/* export_jobs (ERD: ExportJob) - thêm format, created_at, finished_at, error_message */
CREATE TABLE dbo.export_jobs (
    id                  BIGINT IDENTITY(1,1) NOT NULL,
    requested_by        BIGINT              NOT NULL,    -- -> weather_auth_db.users
    status              VARCHAR(20)         NOT NULL CONSTRAINT df_ej_status DEFAULT ('PENDING'),
    format              VARCHAR(10)         NOT NULL CONSTRAINT df_ej_format DEFAULT ('XLSX'),
    filter_criteria     NVARCHAR(MAX)       NOT NULL,
    result_file_path    VARCHAR(1000)       NULL,
    error_message       NVARCHAR(2000)      NULL,
    created_at          DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_ej_created_at DEFAULT (SYSUTCDATETIME()),
    finished_at         DATETIMEOFFSET(3)   NULL,
    CONSTRAINT pk_export_jobs PRIMARY KEY (id),
    CONSTRAINT ck_ej_status CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'EXPIRED')),
    CONSTRAINT ck_ej_format CHECK (format IN ('XLSX', 'CSV')),
    CONSTRAINT ck_ej_filter_json CHECK (ISJSON(filter_criteria) = 1)
);
CREATE INDEX ix_ej_requested_by ON dbo.export_jobs(requested_by, created_at DESC);
GO

/* =====================================================================
   6. NGƯỜI DÙNG: tùy chọn, vị trí, lịch sử, thông báo, nhật ký
   (dữ liệu tài khoản nằm ở weather_auth_db)
   ===================================================================== */

/* user_preferences (ERD: UserPreference) - quan hệ 1-1 với user.
   defaultLocationId -> default_region_id (FK rõ ràng);
   watchedLocations (JSON) -> bảng user_watched_locations. */
CREATE TABLE dbo.user_preferences (
    user_id             BIGINT              NOT NULL,    -- -> weather_auth_db.users
    default_region_id   INT                 NULL,
    unit_system         VARCHAR(10)         NOT NULL CONSTRAINT df_up_unit DEFAULT ('METRIC'),
    language            VARCHAR(5)          NOT NULL CONSTRAINT df_up_lang DEFAULT ('vi'),
    updated_at          DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_up_updated_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_user_preferences PRIMARY KEY (user_id),
    CONSTRAINT ck_up_unit CHECK (unit_system IN ('METRIC', 'IMPERIAL')),
    CONSTRAINT ck_up_lang CHECK (language IN ('vi', 'en')),
    CONSTRAINT fk_up_region FOREIGN KEY (default_region_id) REFERENCES dbo.administrative_boundaries(id)
);
GO

/* user_watched_locations (bổ sung, thay cho cột watchedLocations JSON) */
CREATE TABLE dbo.user_watched_locations (
    user_id         BIGINT              NOT NULL,
    region_id       INT                 NOT NULL,
    created_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_uwl_created_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_user_watched_locations PRIMARY KEY (user_id, region_id),
    CONSTRAINT fk_uwl_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id) ON DELETE CASCADE
);
GO

/* user_location_contexts (ERD: UserLocationContext) - guest dùng session_id */
CREATE TABLE dbo.user_location_contexts (
    id              BIGINT IDENTITY(1,1) NOT NULL,
    user_id         BIGINT              NULL,
    session_id      VARCHAR(100)        NULL,
    region_id       INT                 NULL,
    display_name    NVARCHAR(255)       NULL,
    lat             DECIMAL(9,6)        NULL,
    lon             DECIMAL(9,6)        NULL,
    source          VARCHAR(10)         NOT NULL,
    created_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_ulc_created_at DEFAULT (SYSUTCDATETIME()),
    updated_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_ulc_updated_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_user_location_contexts PRIMARY KEY (id),
    CONSTRAINT ck_ulc_owner CHECK (user_id IS NOT NULL OR session_id IS NOT NULL),
    CONSTRAINT ck_ulc_source CHECK (source IN ('GPS', 'MANUAL', 'IP')),
    CONSTRAINT ck_ulc_latlon CHECK ((lat IS NULL AND lon IS NULL) OR (lat BETWEEN -90 AND 90 AND lon BETWEEN -180 AND 180)),
    CONSTRAINT fk_ulc_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id)
);
CREATE INDEX ix_ulc_user ON dbo.user_location_contexts(user_id, updated_at DESC) WHERE user_id IS NOT NULL;
CREATE INDEX ix_ulc_session ON dbo.user_location_contexts(session_id) WHERE session_id IS NOT NULL;
GO

/* user_search_histories (ERD: UserSearchHistory) - thêm keyword */
CREATE TABLE dbo.user_search_histories (
    id              BIGINT IDENTITY(1,1) NOT NULL,
    user_id         BIGINT              NOT NULL,
    region_id       INT                 NOT NULL,
    keyword         NVARCHAR(255)       NULL,
    searched_at     DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_ush_searched_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_user_search_histories PRIMARY KEY (id),
    CONSTRAINT fk_ush_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id) ON DELETE CASCADE
);
CREATE INDEX ix_ush_user ON dbo.user_search_histories(user_id, searched_at DESC);
GO

/* notification_settings (ERD: NotificationSetting) - thêm region_id, threshold */
CREATE TABLE dbo.notification_settings (
    id                  BIGINT IDENTITY(1,1) NOT NULL,
    user_id             BIGINT              NOT NULL,
    notification_type   VARCHAR(30)         NOT NULL,
    channel             VARCHAR(10)         NOT NULL,
    enabled             BIT                 NOT NULL CONSTRAINT df_ns_enabled DEFAULT (1),
    region_id           INT                 NULL,        -- NULL = áp dụng cho vị trí mặc định
    threshold           NVARCHAR(MAX)       NULL,        -- JSON: {"tempAbove":37,"rainAbove":50}
    updated_at          DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_ns_updated_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_notification_settings PRIMARY KEY (id),
    CONSTRAINT ck_ns_type CHECK (notification_type IN ('SEVERE_WEATHER', 'RAIN_ALERT', 'TEMPERATURE_ALERT', 'DAILY_SUMMARY', 'SYSTEM')),
    CONSTRAINT ck_ns_channel CHECK (channel IN ('IN_APP', 'EMAIL', 'SMS', 'PUSH')),
    CONSTRAINT ck_ns_threshold_json CHECK (ISJSON(threshold) = 1),
    CONSTRAINT fk_ns_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX ux_ns ON dbo.notification_settings(user_id, notification_type, channel, region_id);
GO

/* notification_events (ERD: NotificationEvent) - thêm title, severity, region_id, expires_at */
CREATE TABLE dbo.notification_events (
    id              BIGINT IDENTITY(1,1) NOT NULL,
    type            VARCHAR(30)         NOT NULL,
    severity        VARCHAR(10)         NOT NULL CONSTRAINT df_ne_severity DEFAULT ('INFO'),
    title           NVARCHAR(255)       NOT NULL,
    content         NVARCHAR(MAX)       NOT NULL,
    region_id       INT                 NULL,
    related_entity  VARCHAR(50)         NULL,
    related_id      VARCHAR(50)         NULL,
    created_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_ne_created_at DEFAULT (SYSUTCDATETIME()),
    expires_at      DATETIMEOFFSET(3)   NULL,
    CONSTRAINT pk_notification_events PRIMARY KEY (id),
    CONSTRAINT ck_ne_type CHECK (type IN ('SEVERE_WEATHER', 'RAIN_ALERT', 'TEMPERATURE_ALERT', 'DAILY_SUMMARY', 'SYSTEM')),
    CONSTRAINT ck_ne_severity CHECK (severity IN ('INFO', 'WARNING', 'DANGER')),
    CONSTRAINT fk_ne_region FOREIGN KEY (region_id) REFERENCES dbo.administrative_boundaries(id)
);
CREATE INDEX ix_ne_region_time ON dbo.notification_events(region_id, created_at DESC);
GO

/* user_notifications (ERD: UserNotification) - PK ghép (user_id, event_id) */
CREATE TABLE dbo.user_notifications (
    user_id         BIGINT              NOT NULL,
    event_id        BIGINT              NOT NULL,
    channel         VARCHAR(10)         NOT NULL CONSTRAINT df_un_channel DEFAULT ('IN_APP'),
    is_read         BIT                 NOT NULL CONSTRAINT df_un_is_read DEFAULT (0),
    delivered_at    DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_un_delivered_at DEFAULT (SYSUTCDATETIME()),
    read_at         DATETIMEOFFSET(3)   NULL,
    CONSTRAINT pk_user_notifications PRIMARY KEY (user_id, event_id),
    CONSTRAINT ck_un_channel CHECK (channel IN ('IN_APP', 'EMAIL', 'SMS', 'PUSH')),
    CONSTRAINT ck_un_read CHECK (is_read = 0 OR read_at IS NOT NULL),
    CONSTRAINT fk_un_event FOREIGN KEY (event_id) REFERENCES dbo.notification_events(id) ON DELETE CASCADE
);
CREATE INDEX ix_un_unread ON dbo.user_notifications(user_id, delivered_at DESC) WHERE is_read = 0;
GO

/* audit_logs (ERD: AuditLog) - thêm ip_address, user_agent */
CREATE TABLE dbo.audit_logs (
    id              BIGINT IDENTITY(1,1) NOT NULL,
    user_id         BIGINT              NULL,            -- NULL = hệ thống
    action          VARCHAR(100)        NOT NULL,        -- vd. USER_ROLE_CHANGED, SCENARIO_RUN
    target_entity   VARCHAR(100)        NULL,
    target_id       VARCHAR(100)        NULL,
    result          VARCHAR(10)         NOT NULL,
    before_value    NVARCHAR(MAX)       NULL,
    after_value     NVARCHAR(MAX)       NULL,
    ip_address      VARCHAR(45)         NULL,
    user_agent      NVARCHAR(500)       NULL,
    created_at      DATETIMEOFFSET(3)   NOT NULL CONSTRAINT df_al_created_at DEFAULT (SYSUTCDATETIME()),
    CONSTRAINT pk_audit_logs PRIMARY KEY (id),
    CONSTRAINT ck_al_result CHECK (result IN ('SUCCESS', 'FAILURE')),
    CONSTRAINT ck_al_before_json CHECK (ISJSON(before_value) = 1),
    CONSTRAINT ck_al_after_json CHECK (ISJSON(after_value) = 1)
);
CREATE INDEX ix_al_user_time ON dbo.audit_logs(user_id, created_at DESC);
CREATE INDEX ix_al_target ON dbo.audit_logs(target_entity, target_id);
CREATE INDEX ix_al_time ON dbo.audit_logs(created_at DESC);
GO

/* =====================================================================
   7. SPATIAL INDEX (khung bao Việt Nam kể cả Hoàng Sa, Trường Sa)
   ===================================================================== */
CREATE SPATIAL INDEX six_ab_geometry ON dbo.administrative_boundaries(geometry)
    USING GEOMETRY_AUTO_GRID WITH (BOUNDING_BOX = (100, 5, 120, 25));
CREATE SPATIAL INDEX six_mz_geometry ON dbo.meteorological_zones(geometry)
    USING GEOMETRY_AUTO_GRID WITH (BOUNDING_BOX = (100, 5, 120, 25));
CREATE SPATIAL INDEX six_cda_geometry ON dbo.custom_drawn_areas(polygon_geometry)
    USING GEOMETRY_AUTO_GRID WITH (BOUNDING_BOX = (100, 5, 120, 25));
CREATE SPATIAL INDEX six_gp_location ON dbo.grid_points(location)
    USING GEOMETRY_AUTO_GRID WITH (BOUNDING_BOX = (100, 5, 120, 25));
GO

SET NOEXEC OFF;
GO
PRINT N'Đã tạo xong weather_db.';
GO
