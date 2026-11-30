# ERD – Cơ sở dữ liệu WeatherTwin AI (MongoDB)

Sơ đồ thực thể – quan hệ (ERD **logic**) của toàn bộ dữ liệu hệ thống, vẽ theo đúng schema hiện tại trong
`database/mongodb/01_init_weather_auth_db.js` và `02_init_weather_db.js`.

- **2 database, 42 collection**: `weather_auth_db` (6 collection, authen-service) và `weather_db` (36 collection, các
  service còn lại). Mỗi collection là một **thực thể**.
- **PK** = `_id`. **FK** = trường lưu id / mã của thực thể khác (tham chiếu logic: MongoDB **không có khóa ngoại**, service
  ghi dữ liệu tự đảm bảo toàn vẹn). **UK** = có unique index.
- `users` nằm ở `weather_auth_db`, các thực thể của `weather_db` tham chiếu tới nó qua `userId` / `createdBy` / `runBy` /
  `requestedBy` (tham chiếu **khác database**).
- **Nhúng** (embedded): dữ liệu con luôn đọc / ghi cùng cha được lưu ngay trong document cha (ghi chú "nhúng"), thay cho
  bảng con của SQL – ví dụ `users.roles[]`, `simulation_scenarios.customAreas[]`.
- **Time-series**: `weather_grid_data`, `observed_weather_history` (MongoDB time-series, khóa thời gian + `meta`).
- **TTL**: collection tự xóa bản ghi cũ (ghi chú "TTL").

File trong thư mục này:

| File | Nội dung |
|---|---|
| `README.md` | Tài liệu này, sơ đồ Mermaid (GitHub hiển thị trực tiếp) |
| `weathertwin.dbml` | Cùng ERD dạng DBML: dán vào https://dbdiagram.io để chỉnh bố cục và xuất PNG / PDF |
| `png/`, `svg/` | Ảnh xuất sẵn của từng hình (PNG để chèn Word, SVG để phóng to không vỡ) |

## Ký hiệu (crow's foot)

| Ký hiệu | Nghĩa |
|---|---|
| `\|\|` | đúng một |
| `\|o` | không hoặc một |
| `\|{` | một hoặc nhiều |
| `o{` | không hoặc nhiều |
| đường liền | tham chiếu trực tiếp bằng id / mã |
| đường đứt | liên kết mềm (qua số điện thoại, qua trường đa hình `pointId`, qua điều kiện lọc) |

## Danh sách hình

| Hình | Nhóm | Thực thể |
|---|---|---|
| 0 | Tổng thể | 42 collection |
| 1 | Người dùng & xác thực (`weather_auth_db`) | users, user_credentials, social_accounts, refresh_tokens, otp_codes, audit_logs |
| 2 | Hành chính & địa lý | administrative_boundaries, legacy_boundaries, meteorological_zones, landmarks, grid_points |
| 3 | Bản đồ thời tiết & thiên tai (M1) | weather_layer_configs, region_weather_current, weather_grid_data, weather_grid_forecast, marine_forecasts, tropical_cyclones, river_stations, river_discharge |
| 4 | Dự báo & dữ liệu (M2, M5) | weather_data_sources, raw_weather_ingestions, hourly_forecasts, daily_forecasts, forecast_archive, observed_weather_history, export_jobs |
| 5 | Mô phỏng & model AI (M3, M5) | simulation_scenarios, simulation_sessions, simulation_results, simulation_evaluations, ai_model_versions |
| 6 | Tùy chọn cá nhân & thông báo (M6) | user_preferences, user_location_contexts, user_search_histories, notification_settings, notification_events, user_notifications, user_devices |
| 7 | Hệ thống | job_locks, audit_logs (`weather_db`) |
| 8 | Chatbot (M4) | chat_conversations, chat_messages |

## Hình 0 – Tổng thể

```mermaid
erDiagram
    %% ---------- weather_auth_db ----------
    users ||--o| user_credentials : "_id = userId"
    users ||--o{ social_accounts : "userId"
    users ||--o{ refresh_tokens : "userId"
    users |o..o{ otp_codes : "phone"
    users |o--o{ auth_audit_logs : "userId"
    auth_audit_logs["audit_logs (weather_auth_db)"]

    %% ---------- users -> weather_db (khác database) ----------
    users ||--o| user_preferences : "_id = userId"
    users |o--o{ user_location_contexts : "userId"
    users ||--o{ user_search_histories : "userId"
    users ||--o{ notification_settings : "userId"
    users ||--o{ user_notifications : "userId"
    users ||--o{ user_devices : "userId"
    users |o--o{ notification_events : "createdBy"
    users ||--o{ simulation_scenarios : "createdBy"
    users ||--o{ simulation_sessions : "runBy"
    users ||--o{ export_jobs : "requestedBy"
    users |o--o{ ai_model_versions : "createdBy"
    users |o--o{ audit_logs : "userId"

    %% ---------- hành chính & địa lý ----------
    administrative_boundaries |o--o{ administrative_boundaries : "parentCode"
    administrative_boundaries |o--o{ legacy_boundaries : "mergedIntoCode"
    meteorological_zones |o--|{ administrative_boundaries : "regionCodes[]"
    administrative_boundaries |o--o{ landmarks : "provinceCode, communeCode"
    administrative_boundaries |o--o{ grid_points : "regionCode"

    %% ---------- bản đồ thời tiết & thiên tai ----------
    administrative_boundaries ||--o| region_weather_current : "_id = regionCode"
    grid_points ||--o{ weather_grid_data : "meta.gridId"
    grid_points |o..o{ weather_grid_forecast : "pointId (GRID)"
    administrative_boundaries |o..o{ weather_grid_forecast : "pointId (PROVINCE)"
    administrative_boundaries |o--o{ marine_forecasts : "provinceCode"
    administrative_boundaries }o--o{ tropical_cyclones : "track[].regionCodes"
    administrative_boundaries ||--o{ river_stations : "provinceCode"
    river_stations ||--o| river_discharge : "_id"
    weather_layer_configs

    %% ---------- dự báo & dữ liệu ----------
    weather_data_sources |o--o{ region_weather_current : "sourceCode"
    weather_data_sources |o--o{ weather_grid_data : "meta.sourceCode"
    weather_data_sources ||--o{ hourly_forecasts : "sourceCode"
    weather_data_sources ||--o{ daily_forecasts : "sourceCode"
    weather_data_sources |o--o{ forecast_archive : "sourceCode"
    weather_data_sources |o--o{ observed_weather_history : "meta.sourceCode"
    weather_data_sources ||--o{ raw_weather_ingestions : "sourceCode"
    administrative_boundaries ||--o{ hourly_forecasts : "regionCode"
    administrative_boundaries ||--o{ daily_forecasts : "regionCode"
    administrative_boundaries ||--o{ forecast_archive : "regionCode"
    administrative_boundaries ||--o{ observed_weather_history : "meta.regionCode"
    administrative_boundaries |o--o{ raw_weather_ingestions : "regionCode"

    %% ---------- mô phỏng & model AI ----------
    simulation_scenarios ||--o{ simulation_sessions : "scenarioId"
    ai_model_versions |o--o{ simulation_sessions : "modelVersionId"
    simulation_sessions ||--o{ simulation_results : "sessionId"
    simulation_sessions ||--o{ simulation_evaluations : "sessionId"
    simulation_sessions |o..o{ export_jobs : "filterCriteria.sessionId"
    meteorological_zones |o--o{ simulation_scenarios : "targetZoneCode"
    administrative_boundaries }o--o{ simulation_scenarios : "targetRegionCode, regionCodes[]"
    administrative_boundaries ||--o{ simulation_results : "regionCode"
    administrative_boundaries ||--o{ simulation_evaluations : "regionCode"

    %% ---------- tùy chọn & thông báo ----------
    notification_events ||--o{ user_notifications : "eventId"
    administrative_boundaries |o--o{ notification_events : "regionCode"
    administrative_boundaries |o--o{ notification_settings : "regionCode"
    administrative_boundaries }o--o{ user_preferences : "defaultRegionCode, watchedRegionCodes[]"
    administrative_boundaries |o--o{ user_location_contexts : "regionCode, communeCode"
    administrative_boundaries |o--o{ user_search_histories : "regionCode"

    %% ---------- chatbot ----------
    users ||--o{ chat_conversations : "userId"
    chat_conversations ||--o{ chat_messages : "conversationId"

    %% ---------- hệ thống ----------
    job_locks
```

## Hình 1 – Người dùng & xác thực (`weather_auth_db`)

```mermaid
erDiagram
    users ||--o| user_credentials : "_id = userId"
    users ||--o{ social_accounts : "userId"
    users ||--o{ refresh_tokens : "userId"
    users |o..o{ otp_codes : "phone"
    users |o--o{ auth_audit_logs : "userId"

    users {
        objectId _id PK
        string fullName
        string email UK "unique khi có"
        string phone UK "E.164, unique khi có"
        string organization
        string avatarUrl
        bool emailVerified
        bool phoneVerified
        string status "ACTIVE | LOCKED"
        object[] roles "nhúng: role USER|RESEARCHER|ADMIN, assignedAt, assignedBy"
        string lockReason
        date lockedAt
        string lockedBy FK "người khóa"
        date lastLoginAt
        date createdAt
        date updatedAt
    }
    user_credentials {
        objectId _id PK, FK "= users._id"
        string passwordHash "BCrypt"
        date updatedAt
    }
    social_accounts {
        objectId _id PK
        string userId FK
        string provider UK "GOOGLE | MICROSOFT"
        string providerUserId UK "unique cùng provider"
        string email
        date createdAt
        date lastLoginAt
    }
    refresh_tokens {
        objectId _id PK
        string userId FK
        string tokenHash UK "SHA-256"
        date expiresAt "TTL"
        bool revoked
        date createdAt
    }
    otp_codes {
        objectId _id PK
        string phone "liên kết mềm tới users.phone"
        string codeHash
        date expiresAt "TTL sau 1 giờ"
        int attempts
        bool consumed
        date createdAt
    }
    auth_audit_logs["audit_logs (weather_auth_db)"] {
        objectId _id PK
        string userId FK "null khi đăng nhập sai không rõ tài khoản"
        string userName
        string action "LOGIN, REGISTER, ROLE_CHANGE..."
        string targetEntity
        string targetId
        string targetName
        string result "SUCCESS | FAILURE"
        string errorCode
        object before
        object after
        string ipAddress
        string userAgent
        date createdAt "TTL 180 ngày"
    }
```

## Hình 2 – Hành chính & địa lý

```mermaid
erDiagram
    administrative_boundaries |o--o{ administrative_boundaries : "parentCode (xã thuộc tỉnh)"
    administrative_boundaries |o--o{ legacy_boundaries : "mergedIntoCode"
    meteorological_zones |o--|{ administrative_boundaries : "regionCodes[]"
    administrative_boundaries |o--o{ landmarks : "provinceCode, communeCode"
    administrative_boundaries |o--o{ grid_points : "regionCode"

    administrative_boundaries {
        string _id PK "mã tỉnh 2 số / mã xã 5 số"
        string name
        string searchName "không dấu"
        string level "PROVINCE | COMMUNE"
        string unitType "Tỉnh, Thành phố, Xã, Phường, Đặc khu"
        string parentCode FK "mã tỉnh của xã"
        geojson geometry "Polygon, index 2dsphere"
        geojson centroid
        double[] bbox
        double areaKm2
        double population
        string headquarters
        string[] mergedFrom "tên tỉnh cũ đã gộp"
        date effectiveFrom
        string source
    }
    legacy_boundaries {
        string _id PK "OLD-mã cũ"
        string code
        string name
        string level "PROVINCE | DISTRICT | COMMUNE"
        string mergedIntoCode FK "đơn vị mới sau sáp nhập 2025"
        date effectiveTo
    }
    meteorological_zones {
        string _id PK "B1..B4, N1..N3"
        string name
        geojson geometry
        string description
        string[] regionCodes FK "các tỉnh thành viên"
        date updatedAt
    }
    landmarks {
        string _id PK "slug"
        string name
        string searchName
        string category
        string description
        geojson location "2dsphere"
        string provinceCode FK
        string provinceName
        string communeCode FK
        string coordSource
        string source
        date updatedAt
    }
    grid_points {
        string _id PK "lat,lon"
        geojson location "2dsphere"
        string regionCode FK
    }
```

## Hình 3 – Bản đồ thời tiết & thiên tai (M1)

```mermaid
erDiagram
    administrative_boundaries ||--o| region_weather_current : "_id = regionCode"
    weather_data_sources |o--o{ region_weather_current : "sourceCode"
    grid_points ||--o{ weather_grid_data : "meta.gridId"
    weather_data_sources |o--o{ weather_grid_data : "meta.sourceCode"
    grid_points |o..o{ weather_grid_forecast : "pointId (kind GRID)"
    administrative_boundaries |o..o{ weather_grid_forecast : "pointId (kind PROVINCE)"
    administrative_boundaries |o--o{ marine_forecasts : "provinceCode"
    administrative_boundaries }o--o{ tropical_cyclones : "track[].regionCodes"
    administrative_boundaries ||--o{ river_stations : "provinceCode"
    river_stations ||--o| river_discharge : "_id = mã trạm"

    weather_layer_configs {
        string _id PK "temp, cloud, wind, rain..."
        string displayName
        string metricField "tên chỉ số trong metrics"
        string unit
        array stops "thang màu [giá trị, màu]"
        double[] ticks
        int sortOrder
        bool active
        date updatedAt
    }
    region_weather_current {
        string _id PK, FK "= regionCode"
        date observedAt
        object metrics "bộ chỉ số thời tiết"
        string sourceCode FK
        date updatedAt
    }
    weather_grid_data {
        date observedAt "time-series, TTL 365 ngày"
        object meta "gridId FK, sourceCode FK"
        object metrics
    }
    weather_grid_forecast {
        objectId _id PK
        string pointId FK "lat,lon hoặc mã tỉnh"
        string kind "GRID | PROVINCE"
        date time UK "unique cùng pointId, TTL 1 ngày"
        date issuedAt
        object metrics
    }
    marine_forecasts {
        string _id PK "coast-mã tỉnh, hoang-sa..."
        string provinceCode FK
        string kind "COAST | SEA"
        double lat
        double lon
        date issuedAt "TTL 2 ngày"
        object[] hourly "nhúng: sóng, nhiệt độ nước, dòng chảy"
        object[] daily "nhúng"
    }
    tropical_cyclones {
        string _id PK "eventid GDACS"
        int episodeId
        string name
        string alertLevel "GREEN | ORANGE | RED"
        bool active
        string category "thang Việt Nam"
        double maxWindKmh
        bool affectsVietnam
        double nearestDistanceKm
        date startedAt
        date updatedAt "TTL 60 ngày"
        object position
        object[] track "nhúng: time, lat, lon, windKmh, regionCodes[]"
        geojson cone "nón dự báo"
    }
    river_stations {
        string _id PK "mã trạm"
        string name
        string river
        string provinceCode FK
        geojson location "2dsphere"
        double referenceDischarge
        object thresholds "p50, p90, p98"
        date updatedAt
    }
    river_discharge {
        string _id PK, FK "= river_stations._id"
        string provinceCode FK
        date issuedAt "TTL 7 ngày"
        object[] daily "nhúng: discharge, dischargeMax, dischargeMin"
    }
```

## Hình 4 – Dự báo & dữ liệu (M2, M5)

```mermaid
erDiagram
    weather_data_sources ||--o{ hourly_forecasts : "sourceCode"
    weather_data_sources ||--o{ daily_forecasts : "sourceCode"
    weather_data_sources |o--o{ forecast_archive : "sourceCode"
    weather_data_sources |o--o{ observed_weather_history : "meta.sourceCode"
    weather_data_sources ||--o{ raw_weather_ingestions : "sourceCode"
    administrative_boundaries ||--o{ hourly_forecasts : "regionCode"
    administrative_boundaries ||--o{ daily_forecasts : "regionCode"
    administrative_boundaries ||--o{ forecast_archive : "regionCode"
    administrative_boundaries ||--o{ observed_weather_history : "meta.regionCode"
    administrative_boundaries |o--o{ raw_weather_ingestions : "regionCode"
    users ||--o{ export_jobs : "requestedBy"

    weather_data_sources {
        string _id PK "OPEN_METEO, GDACS..."
        string name
        string type "EXTERNAL_API, SENSOR, SATELLITE..."
        string connectionMethod "REST, FTP, STREAM..."
        string endpointUrl
        string coverageArea
        object config
        string status "ACTIVE | INACTIVE | ERROR"
        date lastSyncAt
        date createdAt
        date updatedAt
    }
    raw_weather_ingestions {
        objectId _id PK
        string sourceCode FK
        string dataType "TABLE, JSON, IMAGE..."
        date collectedAt
        string regionCode FK
        string status "PENDING, PROCESSED, FAILED..."
        string dataPath
        string errorMessage
        date processedAt
        date createdAt
    }
    hourly_forecasts {
        objectId _id PK
        string regionCode FK, UK "unique cùng forecastTime, issuedAt, nguồn"
        date forecastTime
        date issuedAt
        object metrics
        int metricsVersion
        string sourceType "EXTERNAL_API"
        string sourceCode FK
        date createdAt
    }
    daily_forecasts {
        objectId _id PK
        string regionCode FK, UK "unique cùng forecastDate, issuedAt, nguồn"
        string forecastDate "yyyy-MM-dd"
        date issuedAt
        object metrics
        int metricsVersion
        string sourceType "EXTERNAL_API"
        string sourceCode FK
        date createdAt
    }
    forecast_archive {
        objectId _id PK
        string regionCode FK, UK "unique cùng issuedAt"
        date issuedAt
        string sourceType
        string sourceCode FK
        date startTime
        int stepHours
        int leadHours "tối đa 72"
        object series "temp[], humidity[]... theo giờ"
        int metricsVersion
        date createdAt
    }
    observed_weather_history {
        date observedAt "time-series, giữ lâu dài"
        object meta "regionCode FK, granularity HOURLY|DAILY, sourceCode FK"
        object metrics
        int metricsVersion
    }
    export_jobs {
        objectId _id PK
        string requestedBy FK
        string requestedByName
        string status "PENDING, RUNNING, COMPLETED, FAILED, EXPIRED"
        string format "XLSX | CSV"
        string dataset "OBSERVATIONS, INGESTIONS, SIMULATION_RESULTS"
        object filterCriteria "regionCodes, from, to, metrics, sessionId"
        string locale
        string resultFilePath
        string fileName
        double fileSize
        double rowCount
        bool truncated
        string errorCode
        string errorMessage
        date createdAt
        date startedAt
        date finishedAt
        date expiresAt
    }
```

## Hình 5 – Mô phỏng & model AI (M3, M5)

```mermaid
erDiagram
    users ||--o{ simulation_scenarios : "createdBy"
    users ||--o{ simulation_sessions : "runBy"
    users |o--o{ ai_model_versions : "createdBy"
    meteorological_zones |o--o{ simulation_scenarios : "targetZoneCode"
    administrative_boundaries }o--o{ simulation_scenarios : "targetRegionCode, regionCodes[]"
    simulation_scenarios ||--o{ simulation_sessions : "scenarioId"
    ai_model_versions |o--o{ simulation_sessions : "modelVersionId"
    simulation_sessions ||--o{ simulation_results : "sessionId"
    simulation_sessions ||--o{ simulation_evaluations : "sessionId"
    administrative_boundaries ||--o{ simulation_results : "regionCode"
    administrative_boundaries ||--o{ simulation_evaluations : "regionCode"
    simulation_sessions |o..o{ export_jobs : "filterCriteria.sessionId"

    simulation_scenarios {
        objectId _id PK
        string name
        string description
        string createdBy FK
        string areaType "PROVINCE | ZONE | CUSTOM"
        string targetZoneCode FK
        string targetRegionCode FK
        string[] regionCodes FK "các tỉnh kịch bản bao phủ"
        object period "start, end, hours"
        object adjustedParams "temperature, humidity, precipitation..."
        object baseline
        object[] customAreas "nhúng: name, polygon 2dsphere, affectedRegionCodes[], adjustedParams"
        string status "DRAFT | READY | ARCHIVED"
        date createdAt
        date updatedAt
    }
    simulation_sessions {
        objectId _id PK
        string scenarioId FK
        string scenarioName "ảnh chụp lúc chạy"
        string runBy FK
        string modelVersionId FK
        string modelName
        string modelVersion
        string status "QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED"
        int progress "0-100"
        int forecastHours
        string note
        string[] regionCodes
        date periodStart
        date periodEnd
        object adjustedParams
        object[] areaAdjustments "nhúng"
        string errorCode
        string errorMessage
        object evaluation "tóm tắt đánh giá MAE, RMSE, bias"
        date createdAt
        date startedAt
        date finishedAt
    }
    simulation_results {
        objectId _id PK
        string sessionId FK, UK "unique cùng forecastHour, regionCode"
        string regionCode FK
        date forecastHour
        object predictedMetrics "kết quả mô phỏng"
        object baselineMetrics "dự báo gốc"
        string baselineSource "FORECAST | FORECAST_ARCHIVE | OBSERVED"
        date createdAt
    }
    simulation_evaluations {
        objectId _id PK
        string sessionId FK, UK "unique cùng regionCode, evalTime, metricType"
        string regionCode FK
        date evalTime
        string metricType
        double predictedValue
        double actualValue "lấy từ observed_weather_history"
        double error "predicted - actual"
        date createdAt
    }
    ai_model_versions {
        objectId _id PK
        string name UK "unique cùng version"
        string version
        string purpose "SIMULATION"
        string status "DRAFT, TRAINING, TESTING, DEPLOYED, RETIRED"
        string framework
        object metrics "RMSE, MAE theo hạn"
        object trainingInfo
        string artifactPath "thư mục model.json"
        string changelog
        date deployedAt
        string createdBy FK
        date createdAt
        date updatedAt
    }
```

## Hình 6 – Tùy chọn cá nhân & thông báo (M6)

```mermaid
erDiagram
    users ||--o| user_preferences : "_id = userId"
    users |o--o{ user_location_contexts : "userId"
    users ||--o{ user_search_histories : "userId"
    users ||--o{ notification_settings : "userId"
    users ||--o{ user_notifications : "userId"
    users ||--o{ user_devices : "userId"
    users |o--o{ notification_events : "createdBy"
    notification_events ||--o{ user_notifications : "eventId"
    administrative_boundaries }o--o{ user_preferences : "defaultRegionCode, watchedRegionCodes[]"
    administrative_boundaries |o--o{ user_location_contexts : "regionCode, communeCode"
    administrative_boundaries |o--o{ user_search_histories : "regionCode"
    administrative_boundaries |o--o{ notification_settings : "regionCode"
    administrative_boundaries |o--o{ notification_events : "regionCode"

    user_preferences {
        string _id PK, FK "= users._id"
        string defaultRegionCode FK
        string tempUnit "C | F"
        string windUnit "kmh | ms"
        string language "vi | en"
        string themeMode "auto | light | dark"
        string[] watchedRegionCodes FK "địa điểm yêu thích"
        object[] commuteWindows "nhúng: start, end"
        object notifications "nhúng: enabled, scope, minLevel, quietHours"
        date updatedAt
    }
    user_location_contexts {
        objectId _id PK
        string userId FK "null với khách"
        string sessionId "khách"
        string regionCode FK
        string communeCode FK
        string displayName
        geojson location "2dsphere"
        double accuracyMeters
        string source "GPS | MANUAL | IP"
        date createdAt
        date updatedAt "TTL 30 ngày"
    }
    user_search_histories {
        objectId _id PK
        string userId FK
        string query
        string regionCode FK
        string placeName
        geojson location
        date searchedAt "TTL 180 ngày"
    }
    notification_settings {
        objectId _id PK
        string userId FK, UK "unique cùng loại, kênh, regionCode"
        string notificationType "SEVERE_WEATHER, RAIN_ALERT..."
        string channel "IN_APP"
        bool enabled
        string regionCode FK
        object threshold
        date updatedAt
    }
    notification_events {
        objectId _id PK
        string type "SEVERE_WEATHER, TEMPERATURE_ALERT, SYSTEM..."
        string severity "INFO | WARNING | DANGER"
        string title
        string content
        string messageKey
        array params
        string regionCode FK
        string audience "ALL | REGION"
        string link
        string dedupeKey UK "chống trùng"
        string createdBy FK "quản trị viên gửi"
        string relatedEntity
        string relatedId
        date createdAt
        date expiresAt "TTL"
    }
    user_notifications {
        objectId _id PK
        string userId FK, UK "unique cùng eventId"
        string eventId FK
        string channel
        string type
        bool isRead
        bool deleted
        date deliveredAt
        date readAt
        date eventCreatedAt
        date expiresAt "TTL"
    }
    user_devices {
        objectId _id PK
        string token UK "FCM registration token"
        string userId FK
        string platform "ANDROID | IOS | WEB"
        string locale "vi | en"
        string appVersion
        date createdAt
        date lastSeenAt "TTL 60 ngày"
    }
```

## Hình 7 – Hệ thống

```mermaid
erDiagram
    users |o--o{ audit_logs : "userId"

    audit_logs["audit_logs (weather_db)"] {
        objectId _id PK
        string userId FK
        string userName
        string action
        string targetEntity
        string targetId
        string result "SUCCESS | FAILURE"
        object before
        object after
        string ipAddress
        string userAgent
        date createdAt
    }
    job_locks {
        string _id PK "tên job : mốc bắt đầu lượt"
        string job
        date slotStart
        string owner "instance giành lượt"
        date createdAt "TTL 2 ngày"
    }
```

## Hình 8 – Chatbot (M4)

```mermaid
erDiagram
    users ||--o{ chat_conversations : "userId"
    chat_conversations ||--o{ chat_messages : "conversationId"

    chat_conversations {
        objectId _id PK
        string userId FK
        string title
        string lastIntent "ngữ cảnh lượt trước"
        string lastTimeScope
        string lastRegionCode
        string lastProvinceCode
        string lastRegionName
        object lastAdjustments
        int lastHours
        date createdAt
        date updatedAt "TTL 7 ngày"
    }
    chat_messages {
        objectId _id PK
        string conversationId FK
        string role "USER | ASSISTANT"
        string content
        string intent
        object metadata
        object pendingAction "thẻ mô phỏng chờ xác nhận"
        date createdAt "TTL 7 ngày"
    }
```

## Ghi chú thiết kế

- **Vì sao nhúng thay vì tách bảng**: `users.roles[]` (vài vai trò, luôn đọc cùng user khi tạo JWT),
  `simulation_scenarios.customAreas[]` (vùng vẽ chỉ thuộc một kịch bản, vẫn truy vấn không gian nhờ 2dsphere),
  `user_preferences.watchedRegionCodes[]`, `meteorological_zones.regionCodes[]` (danh sách ngắn, ít đổi). Bảng ánh xạ đầy đủ
  ERD SQL cũ → MongoDB và lý do: `database/mongodb/README.md`, mục "Ánh xạ từ SQL Server / ERD cũ".
- **`pointId` đa hình** của `weather_grid_forecast`: `kind = GRID` thì trỏ `grid_points._id` (`"lat,lon"`), `kind = PROVINCE`
  thì trỏ mã tỉnh (`administrative_boundaries._id`).
- **Ảnh chụp dữ liệu**: `simulation_sessions` chép tên kịch bản / model, `user_notifications` chép `type`, `expiresAt` của sự
  kiện – để danh sách đọc nhanh không cần ghép và kết quả không đổi khi bản gốc bị sửa.
- **`simulation_evaluations.actualValue`** lấy từ `observed_weather_history` lúc đánh giá (không lưu tham chiếu).
- `hourly_forecasts` / `daily_forecasts` còn khai báo `sourceType = AI_MODEL` + `modelVersionId` trong validator từ thiết kế
  ban đầu nhưng **không dùng** (hệ thống không dự báo bằng AI), nên không vẽ quan hệ với `ai_model_versions`.
