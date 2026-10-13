# Database - Weather Forecast

## MongoDB (đang dùng)

**MongoDB là nơi lưu dữ liệu chính** của hệ thống: `weather_auth_db` (authen-service) và `weather_db` (dữ liệu nghiệp vụ).
Script, cách chạy và ánh xạ từ bảng SQL cũ: xem [`mongodb/README.md`](mongodb/README.md).

Thay đổi gần nhất của `01_init_weather_auth_db.js` (chạy lại script để cập nhật, không mất dữ liệu): collection mới `audit_logs`
(nhật ký đăng nhập / đăng xuất / đăng ký / đổi mật khẩu / quản trị người dùng của authen-service; validator, index
`ix_audit_user_time`, `ix_audit_action_time`, `ix_audit_target`, TTL `ttl_audit_created` 180 ngày, đổi bằng
`WF_AUDIT_RETENTION_DAYS`); `users` thêm trường `lockReason` / `lockedAt` / `lockedBy` và index `ix_users_roles`,
`ix_users_created` cho trang quản trị.

Thay đổi gần nhất của `02_init_weather_db.js` (chạy lại script để cập nhật validator, không mất dữ liệu):

- Thông báo (service1 `/api/v1/notifications`, chi tiết ở README gốc mục "service1: thông báo"): `notification_events` thêm
  `dedupeKey` (khóa chống trùng, index unique partial `ux_events_dedupe`), `messageKey` + `params` (dịch lại theo Accept-Language;
  `title` / `content` vẫn lưu bản tiếng Việt), `audience` (`ALL` | `REGION`), `link` (đường dẫn FE), `createdBy` (quản trị viên gửi),
  index `ix_events_type_time`; `user_notifications` thêm `type`, `deleted`, `eventCreatedAt`, `expiresAt` (TTL
  `ttl_user_notifications_expires`, dọn cùng sự kiện), index `ix_user_notifications_list`; `user_preferences.notifications`
  (phần chung của cài đặt: `enabled`, `scope` `FAVORITES` | `DEFAULT`, `minLevel`, `quietHours { enabled, start, end }`,
  `createdAt`, `updatedAt`); `notification_settings` giữ nguyên (mỗi loại một dòng, kênh `IN_APP`, `regionCode` null).
  service1 ghi thêm `user_preferences.notifications` và `defaultRegionCode` (vị trí mặc định chọn trong cài đặt thông báo).
- 5 collection mới của service1: `weather_grid_forecast` (dự báo 48 giờ của lưới + 34 điểm tỉnh, TTL theo `time`),
  `marine_forecasts` (Open-Meteo Marine), `tropical_cyclones` (bão GDACS), `river_stations` (trạm sông + ngưỡng P50 / P90 / P98),
  `river_discharge` (lưu lượng GloFAS theo ngày); validator + index + TTL, index trùng tên với `config/MongoIndexInitializer`.
- `METRICS` liệt kê đủ tên trường đang dùng (service1: `dewPoint`, `visibility` km, `cape`...; service2 giờ / ngày: `wetBulb`,
  `snowfall`, `cloudCoverLow`..., `thunderRisk` chuỗi, `sunrise` / `sunset` kiểu date, `moonPhaseKey` chuỗi); vẫn cho phép trường
  khác. `hourly_forecasts` / `daily_forecasts` (và `observed_weather_history`, time-series không validator) có thêm `metricsVersion`
  (int; 2 = `pressure` là áp suất mực nước biển, thiếu = phiên bản 1, áp suất bề mặt).
- Trước đó: `user_preferences.commuteWindows` (`[{ start: "HH:mm", end: "HH:mm" }]`). `hourly_forecasts` / `daily_forecasts` chỉ do
  service2 ghi (cảnh báo của service1 lấy dự báo qua API service2). service1 ghi `user_preferences` (`watchedRegionCodes`,
  `commuteWindows`, `updatedAt`).

`03_seed_weather_db.js`: 12 lớp bản đồ (thêm `humidity`, `pressure`, `visibility`, `uv`, `dewPoint`, `gusts`, `thunder`,
`feelsLike`), nguồn `OPEN_METEO_MARINE`, `OPEN_METEO_FLOOD`, `GDACS`. 34 tỉnh ghi bằng `updateOne` (không còn `replaceOne`):
`$set` trường thuộc tính (`name`, `searchName`, `unitType`, `areaKm2`, `population`, `headquarters`, `mergedFrom`,
`effectiveFrom`, `source`), `$setOnInsert` hình học / cấp (`geometry`, `centroid`, `bbox`, `level`, `parentCode`) khi bản ghi chưa
có; trường do service1 GeoSeeder ghi (`fullName`, `region`, `sourceVersion`, hình học đã cập nhật) được giữ nguyên.

```bash
mongosh "mongodb://localhost:27017" --file database/mongodb/01_init_weather_auth_db.js
mongosh "mongodb://localhost:27017" --file database/mongodb/02_init_weather_db.js
mongosh "mongodb://localhost:27017" --file database/mongodb/03_seed_weather_db.js
```

Phần SQL Server dưới đây **chỉ giữ để tham khảo** (thiết kế bảng, ERD), không còn dùng khi chạy hệ thống.

---

## SQL Server (tham khảo)

### Chạy script

Thứ tự bắt buộc:

| # | File | Nội dung |
|---|---|---|
| 1 | `sqlserver/01_create_weather_auth_db.sql` | DB `weather_auth_db` (authen-service): 6 bảng tài khoản, đăng nhập |
| 2 | `sqlserver/02_create_weather_db.sql` | DB `weather_db`: 28 bảng nghiệp vụ |
| 3 | `sqlserver/03_seed_weather_db.sql` | Dữ liệu ban đầu: nguồn Open-Meteo, 4 lớp bản đồ, 34 tỉnh/thành kèm ranh giới |

SSMS: mở từng file rồi Execute. Dòng lệnh (cần `-f 65001` để đọc đúng tiếng Việt):

```powershell
cd database\sqlserver
sqlcmd -S localhost -E -C -b -f 65001 -i 01_create_weather_auth_db.sql
sqlcmd -S localhost -E -C -b -f 65001 -i 02_create_weather_db.sql
sqlcmd -S localhost -E -C -b -f 65001 -i 03_seed_weather_db.sql
```

- Script 01, 02 tự dừng nếu bảng đã tồn tại (không ghi đè dữ liệu).
- Script 03 chạy lại nhiều lần không bị trùng.
- Yêu cầu SQL Server 2019 trở lên (đã chạy thử trên SQL Server 2022 Developer).

### Kết nối từ Spring Boot

Driver JDBC của SQL Server **chỉ kết nối qua TCP**. Cần bảo đảm:

1. Instance chứa 2 database này **nghe TCP ở một cổng riêng**. Nếu máy có nhiều instance cùng cấu hình cổng 1433 thì
   chỉ instance khởi động trước chiếm được cổng. Đổi cổng tại SQL Server Configuration Manager →
   SQL Server Network Configuration → Protocols for `<instance>` → TCP/IP → IP Addresses → IPAll → TCP Port
   (vd. `1435`), rồi restart service của instance đó. Sửa `jdbc:sqlserver://localhost:<cổng>` trong
   `config-service/.../authen-service/application.yml` cho khớp.
2. Một trong hai cách đăng nhập:
   - **SQL login** (khuyên dùng cho ứng dụng): bật *SQL Server and Windows Authentication mode* (Properties của server →
     Security), restart, rồi tạo login riêng thay vì dùng `sa`:
     ```sql
     CREATE LOGIN weather_app WITH PASSWORD = N'<mật khẩu mạnh>', CHECK_POLICY = ON;
     USE weather_auth_db; CREATE USER weather_app FOR LOGIN weather_app;
     ALTER ROLE db_datareader ADD MEMBER weather_app; ALTER ROLE db_datawriter ADD MEMBER weather_app;
     USE weather_db;      CREATE USER weather_app FOR LOGIN weather_app;
     ALTER ROLE db_datareader ADD MEMBER weather_app; ALTER ROLE db_datawriter ADD MEMBER weather_app;
     ```
   - **Windows login**: thêm `integratedSecurity=true` vào URL và đặt `mssql-jdbc_auth-12.4.2.x64.dll`
     (Maven Central, `com.microsoft.sqlserver:mssql-jdbc_auth:12.4.2.x64`) vào `-Djava.library.path`.

authen-service dùng `ddl-auto: validate`: Hibernate chỉ kiểm tra entity khớp bảng và không tự sửa DB.
Thay đổi cấu trúc bảng thì sửa script SQL trước, rồi sửa entity.

### Quy ước

- Tên bảng/cột: snake_case tiếng Anh. Ánh xạ từ ERD cũ: `hoTen → full_name`, `sdt → phone`, `donViCongTac → organization`.
- Khóa chính: `BIGINT`/`INT IDENTITY` (ERD cũ ghi `string`). Bảng danh mục dùng mã tự nhiên (`layer_type`, `zone_code`).
- Thời gian: `DATETIMEOFFSET` lưu UTC (khớp `java.time.Instant`). Ngày: `DATE`.
- JSON: `NVARCHAR(MAX)` + `CHECK (ISJSON(...) = 1)`. SQL Server không có `jsonb`.
- Không gian: `GEOMETRY`, SRID 4326 (WGS84), có spatial index khung Việt Nam kể cả Hoàng Sa, Trường Sa.
- Tách 2 database theo microservice. Các cột `user_id`, `created_by`, `run_by`, `requested_by` trong `weather_db`
  tham chiếu `weather_auth_db.users(id)`. SQL Server không có khóa ngoại giữa 2 database nên kiểm tra ở tầng service.

### Thay đổi so với ERD cũ

#### Sửa lỗi
| Bảng | Vấn đề | Cách sửa |
|---|---|---|
| `WeatherGridData` | PK chỉ là `gridPointId` nên mỗi điểm lưới chỉ lưu được 1 thời điểm | Tách `grid_points` + `weather_grid_data`, PK `(grid_point_id, observed_at)` |
| `RegionWeatherCurrent` | Không có PK | PK `region_id`, chỉ giữ bản mới nhất. Lịch sử nằm ở `observed_weather_history` |
| `HourlyForecast`, `DailyForecast` | Không biết bản dự báo được tạo lúc nào, cập nhật sẽ ghi đè hoặc trùng | Thêm `issued_at` + unique index. CHECK: `AI_MODEL` phải có model, `EXTERNAL_API` phải có nguồn |
| `AdministrativeBoundary` | Sáp nhập 2025 dùng lại mã tỉnh (mã 24: Bắc Giang cũ, Bắc Ninh mới), dữ liệu lịch sử bị đứt | PK thay thế `id`, thêm `effective_from/effective_to`, bảng `boundary_merge_mappings` |
| `jsonb`, `geometry string` | Không có trên SQL Server / sai kiểu | `NVARCHAR(MAX)` + ISJSON, `GEOMETRY` |
| `SimulationEvaluation` | Không biết đánh giá cho vùng nào | Thêm `region_id`. `error` là cột tính toán |
| `SimulationScenario.targetArea` | Kiểu string mơ hồ | `target_zone_code` / `target_region_id` (FK) |
| `UserPreference.defaultLocationId` | Không rõ trỏ bảng nào | `default_region_id` FK |
| `UserPreference.watchedLocations` (JSON) | Không kiểm tra được mã vùng | Bảng `user_watched_locations` |
| `RawWeatherIngestion.dataPathOrContent` | 1 cột chứa 2 loại dữ liệu | `data_path` + `content`. `sourceId → data_source_id` |
| `UserNotification`, `BoundaryZoneMapping` | Chưa có PK | PK ghép |
| `UserRole.assignedBy`, các `regionCode` | Chưa có FK | Thêm FK |

#### Bổ sung
- Bảng: `social_accounts`, `refresh_tokens`, `otp_codes` (đăng nhập SSO/OTP), `boundary_merge_mappings`, `grid_points`, `user_watched_locations`.
- `users`: `status`, `avatar_url`, `email_verified`, `phone_verified`, `created_at`, `updated_at`. Email/SĐT duy nhất bằng filtered unique index (cho phép nhiều NULL).
- `administrative_boundaries`: `unit_type`, `centroid_lat/lon`, `area_km2`, `population`, `headquarters`, `search_name` (tên bỏ dấu để tìm "ha noi").
- `ai_model_versions`: `version`, `metrics`, `artifact_path`. `export_jobs`: `format`, `finished_at`, `error_message`.
- `notification_events`: `title`, `severity`, `region_id`. `notification_settings`: `region_id`, `threshold`.
- `audit_logs`: `ip_address`, `user_agent`. Hầu hết bảng có `created_at`/`updated_at`.
- CHECK cho mọi cột trạng thái/loại (enum), CHECK ISJSON cho mọi cột JSON.

### ERD

Dán vào [mermaid.live](https://mermaid.live) để xem. Chỉ ghi khóa và cột chính; đầy đủ xem script.

#### weather_auth_db

```mermaid
erDiagram
    users ||--o| user_credentials : "có mật khẩu"
    users ||--o{ user_roles : "có vai trò"
    users ||--o{ social_accounts : "liên kết SSO"
    users ||--o{ refresh_tokens : "phiên đăng nhập"

    users {
        bigint id PK
        nvarchar full_name
        varchar email UK "filtered unique"
        varchar phone UK "filtered unique"
        nvarchar organization
        varchar status "ACTIVE | LOCKED"
        bit email_verified
        bit phone_verified
    }
    user_credentials {
        bigint user_id PK,FK
        varchar password_hash "BCrypt"
    }
    user_roles {
        bigint id PK
        bigint user_id FK
        varchar role "USER | RESEARCHER | ADMIN"
        bigint assigned_by FK
    }
    social_accounts {
        bigint id PK
        bigint user_id FK
        varchar provider "GOOGLE | MICROSOFT"
        varchar provider_user_id
    }
    refresh_tokens {
        bigint id PK
        bigint user_id FK
        varchar token_hash UK "SHA-256"
        datetimeoffset expires_at
        bit revoked
    }
    otp_codes {
        bigint id PK
        varchar phone
        varchar code_hash
        datetimeoffset expires_at
        int attempts
    }
```

#### weather_db

```mermaid
erDiagram
    administrative_boundaries ||--o{ administrative_boundaries : "cha - con"
    administrative_boundaries ||--o{ boundary_merge_mappings : "tỉnh cũ / mới"
    administrative_boundaries ||--o{ boundary_zone_mappings : ""
    meteorological_zones ||--o{ boundary_zone_mappings : ""

    administrative_boundaries ||--o| region_weather_current : "hiện tại"
    administrative_boundaries ||--o{ hourly_forecasts : ""
    administrative_boundaries ||--o{ daily_forecasts : ""
    administrative_boundaries ||--o{ observed_weather_history : ""
    administrative_boundaries ||--o{ raw_weather_ingestions : ""
    administrative_boundaries ||--o{ grid_points : ""
    grid_points ||--o{ weather_grid_data : ""

    weather_data_sources ||--o{ raw_weather_ingestions : ""
    weather_data_sources ||--o{ region_weather_current : ""
    weather_data_sources ||--o{ hourly_forecasts : ""
    weather_data_sources ||--o{ daily_forecasts : ""
    weather_data_sources ||--o{ observed_weather_history : ""
    weather_data_sources ||--o{ weather_grid_data : ""
    ai_model_versions ||--o{ hourly_forecasts : ""
    ai_model_versions ||--o{ daily_forecasts : ""
    ai_model_versions ||--o{ simulation_sessions : ""

    meteorological_zones ||--o{ simulation_scenarios : "vùng mục tiêu"
    administrative_boundaries ||--o{ simulation_scenarios : "tỉnh mục tiêu"
    simulation_scenarios ||--o{ custom_drawn_areas : ""
    simulation_scenarios ||--o{ simulation_sessions : ""
    simulation_sessions ||--o{ simulation_results : ""
    simulation_sessions ||--o{ simulation_evaluations : ""
    administrative_boundaries ||--o{ simulation_results : ""
    administrative_boundaries ||--o{ simulation_evaluations : ""

    administrative_boundaries ||--o{ user_preferences : "vị trí mặc định"
    administrative_boundaries ||--o{ user_watched_locations : ""
    administrative_boundaries ||--o{ user_location_contexts : ""
    administrative_boundaries ||--o{ user_search_histories : ""
    administrative_boundaries ||--o{ notification_settings : ""
    administrative_boundaries ||--o{ notification_events : ""
    notification_events ||--o{ user_notifications : ""

    administrative_boundaries {
        int id PK
        varchar code "mã tỉnh, UK cùng effective_from"
        nvarchar name
        varchar search_name
        varchar level "PROVINCE | COMMUNE"
        int parent_id FK
        geometry geometry
        date effective_from
        date effective_to
    }
    boundary_merge_mappings {
        int old_region_id PK,FK
        int new_region_id PK,FK
        date merged_on
    }
    meteorological_zones {
        varchar zone_code PK
        geometry geometry
    }
    boundary_zone_mappings {
        int region_id PK,FK
        varchar zone_code PK,FK
        decimal overlap_ratio
    }
    weather_data_sources {
        int id PK
        varchar code UK
        varchar type
        varchar status
    }
    ai_model_versions {
        int id PK
        nvarchar name
        varchar version
        varchar purpose
        varchar status
    }
    weather_layer_configs {
        varchar layer_type PK
        varchar metric_field
        nvarchar color_scale "JSON"
        nvarchar thresholds "JSON"
    }
    region_weather_current {
        int region_id PK,FK
        datetimeoffset observed_at
        nvarchar metrics_data "JSON"
        int data_source_id FK
    }
    grid_points {
        bigint id PK
        decimal lat
        decimal lon
        geometry location "tính từ lat/lon"
    }
    weather_grid_data {
        bigint grid_point_id PK,FK
        datetimeoffset observed_at PK
        nvarchar metrics_data "JSON"
    }
    hourly_forecasts {
        bigint id PK
        int region_id FK
        datetimeoffset forecast_time
        datetimeoffset issued_at
        nvarchar forecast_metrics "JSON"
        varchar source_type "AI_MODEL | EXTERNAL_API"
        int model_version_id FK
        int data_source_id FK
    }
    daily_forecasts {
        bigint id PK
        int region_id FK
        date forecast_date
        datetimeoffset issued_at
        nvarchar forecast_metrics "JSON"
    }
    observed_weather_history {
        bigint id PK
        int region_id FK
        varchar granularity "HOURLY | DAILY"
        datetimeoffset observed_at
        nvarchar actual_metrics "JSON"
    }
    raw_weather_ingestions {
        bigint id PK
        int data_source_id FK
        varchar data_type
        varchar status
    }
    simulation_scenarios {
        bigint id PK
        bigint created_by "-> users"
        varchar target_zone_code FK
        int target_region_id FK
        nvarchar adjusted_params "JSON"
    }
    custom_drawn_areas {
        bigint id PK
        bigint scenario_id FK
        geometry polygon_geometry
    }
    simulation_sessions {
        bigint id PK
        bigint scenario_id FK
        bigint run_by "-> users"
        int model_version_id FK
        varchar status
    }
    simulation_results {
        bigint id PK
        bigint session_id FK
        int region_id FK
        datetimeoffset forecast_hour
    }
    simulation_evaluations {
        bigint id PK
        bigint session_id FK
        int region_id FK
        varchar metric_type
        float error "predicted - actual"
    }
    export_jobs {
        bigint id PK
        bigint requested_by "-> users"
        varchar status
        varchar format
    }
    user_preferences {
        bigint user_id PK "-> users"
        int default_region_id FK
    }
    user_watched_locations {
        bigint user_id PK "-> users"
        int region_id PK,FK
    }
    user_location_contexts {
        bigint id PK
        bigint user_id "-> users, NULL = khách"
        varchar session_id
        int region_id FK
    }
    user_search_histories {
        bigint id PK
        bigint user_id "-> users"
        int region_id FK
    }
    notification_settings {
        bigint id PK
        bigint user_id "-> users"
        varchar notification_type
        varchar channel
    }
    notification_events {
        bigint id PK
        varchar type
        varchar severity
        int region_id FK
    }
    user_notifications {
        bigint user_id PK "-> users"
        bigint event_id PK,FK
        bit is_read
    }
    audit_logs {
        bigint id PK
        bigint user_id "-> users"
        varchar action
        varchar target_entity
    }
```
