# Database - Weather Forecast (MongoDB)

MongoDB là nơi lưu dữ liệu chính của hệ thống (thay SQL Server). Yêu cầu MongoDB 6.3+ (đã chạy trên 8.0.8 standalone,
không auth, không replica set nên **không dùng transaction nhiều document**).

## Chạy script

Chạy từ thư mục gốc repo backend, theo thứ tự:

```bash
mongosh "mongodb://localhost:27017" --file database/mongodb/01_init_weather_auth_db.js
mongosh "mongodb://localhost:27017" --file database/mongodb/02_init_weather_db.js
mongosh "mongodb://localhost:27017" --file database/mongodb/03_seed_weather_db.js
```

| # | File | Nội dung |
|---|---|---|
| 1 | `01_init_weather_auth_db.js` | DB `weather_auth_db` (authen-service): 6 collection (gồm nhật ký `audit_logs`), validator, index |
| 2 | `02_init_weather_db.js` | DB `weather_db`: 36 collection nghiệp vụ (2 time-series), validator, index |
| 3 | `03_seed_weather_db.js` | Nguồn dữ liệu (Open-Meteo, Open-Meteo Archive, Open-Meteo Marine, Open-Meteo Flood, GDACS, RainViewer), 12 lớp bản đồ, 34 tỉnh/thành kèm ranh giới (tỉnh đã có chỉ `$set` trường thuộc tính, hình học chỉ ghi khi thêm mới; giữ trường do service1 ghi) |

- **Chạy lại bao nhiêu lần cũng được**: collection đã có thì chỉ cập nhật validator (`collMod`), index trùng tên
  thì bỏ qua, seed upsert theo `_id`. Không script nào xóa dữ liệu.
- authen-service và service1 cũng tự tạo index mình dùng khi khởi động (`config/MongoIndexInitializer`, **cùng tên index**
  với script), nên chạy script trước hay sau service đều được. Validator chỉ do script tạo. Thêm / đổi index thì sửa cả hai nơi.
- Validator: `$jsonSchema`, `validationLevel: moderate`, `validationAction: error`. Chỉ kiểm tra trường bắt buộc,
  kiểu, enum; **cho phép trường thêm** (vd. `_class` của Spring Data).
- Chạy thử trên DB khác bằng biến môi trường, rồi xóa DB thử:
  ```bash
  WF_AUTH_DB=wf_test_auth WF_DB=wf_test_core mongosh --file database/mongodb/01_init_weather_auth_db.js   # tương tự 02, 03
  mongosh --eval 'db.getSiblingDB("wf_test_auth").dropDatabase(); db.getSiblingDB("wf_test_core").dropDatabase()'
  ```
  `WF_PROVINCES_GEOJSON` đổi đường dẫn file ranh giới cho script 03.

### Ranh giới 34 tỉnh

`data/provinces-34.geojson` sinh từ `weather_forecast_frontend/public/geo/vn-34-provinces.geojson` bằng
`tools/repair_provinces.py` (cần `pip install shapely`). File gốc có 2 tỉnh tự cắt (`51` Quảng Ngãi, `22` Quảng Ninh)
làm 2dsphere báo `Can't extract geo keys`. Script sửa bằng `make_valid` + `orient`, giữ đảo: bbox `48` Đà Nẵng tới
kinh độ 112.78 (Hoàng Sa), `56` Khánh Hòa tới 117.39 (Trường Sa). Cả 34 tỉnh đã chèn thử được vào index 2dsphere.

Kiểm tra nhanh:

```js
use weather_db
db.administrative_boundaries.find({ geometry: { $geoIntersects: { $geometry: { type: "Point", coordinates: [105.8522, 21.0287] } } } }, { name: 1 })
// -> { _id: "01", name: "Hà Nội" }
```

## Lưu ý cho code Java (Spring Data MongoDB)

- Spring Data **không ghi trường null** (bỏ trường). Validator vì vậy chỉ bắt buộc vài trường cốt lõi; trường
  "có thể null" chấp nhận cả thiếu lẫn `null`.
- `@Id String` có dạng hex 24 ký tự bị Spring tự đổi thành `ObjectId`. Với `user_credentials._id` và
  `user_preferences._id` (= userId) nên dùng `@MongoId(FieldType.STRING)`; validator vẫn chấp nhận cả hai kiểu.
- Các tham chiếu `userId`, `createdBy`, `runBy`, `requestedBy` là **chuỗi hex** của `weather_auth_db.users._id`.
  Không join giữa 2 DB, kiểm tra ở tầng service.
- Thời gian lưu kiểu `date` (UTC), khớp `java.time.Instant`. `daily_forecasts.forecastDate` là chuỗi `YYYY-MM-DD`.
- GeoJSON theo thứ tự `[kinh độ, vĩ độ]`.

## Collection

### weather_auth_db

| Collection | Nội dung | Index |
|---|---|---|
| `users` | Tài khoản; `roles` nhúng dạng mảng `{ role, assignedAt, assignedBy }`; `lockReason`, `lockedAt`, `lockedBy` chỉ có khi `status` = `LOCKED` (quản trị viên khóa, mở khóa thì `$unset`) | `ux_users_email`, `ux_users_phone` (unique, partial: chỉ khi là string), `ix_users_status`, `ix_users_roles` (`roles.role`), `ix_users_created` (`createdAt` giảm dần) |
| `user_credentials` | Mật khẩu BCrypt, `_id` = userId | - |
| `social_accounts` | Liên kết Google/Microsoft | `ux_social_provider_uid` (unique), `ix_social_user` |
| `refresh_tokens` | SHA-256 của refresh token | `ux_refresh_token_hash` (unique), `ix_refresh_user`, `ttl_refresh_expires` (xóa khi hết hạn) |
| `otp_codes` | OTP qua SMS (lưu hash) | `ix_otp_phone_created`, `ttl_otp_expires` (xóa 1 giờ sau khi hết hạn) |
| `audit_logs` | Nhật ký thao tác (cùng cấu trúc `audit_logs` của `weather_db`, thêm `targetName`, `errorCode`): `userId`, `userName`, `action` (`LOGIN`, `LOGOUT`, `REGISTER`, `PASSWORD_CHANGE`, `ROLE_CHANGE`, `USER_LOCK`, `USER_UNLOCK`, `USER_CREATE`, `PROFILE_UPDATE`), `targetEntity` / `targetId` / `targetName`, `result` `SUCCESS` / `FAILURE`, `errorCode`, `before` / `after`, `ipAddress`, `userAgent`, `createdAt`. Chỉ authen-service ghi (chèn mới, không sửa) | `ix_audit_user_time`, `ix_audit_action_time`, `ix_audit_target`, `ttl_audit_created` (`createdAt`, mặc định 180 ngày = `app.audit.retention`; script đọc `WF_AUDIT_RETENTION_DAYS`, authen-service khi khởi động chỉnh TTL theo cấu hình của nó bằng `collMod`) |

### weather_db

| Nhóm | Collection | Ghi chú |
|---|---|---|
| Ranh giới | `administrative_boundaries` | Chỉ đơn vị **hiện hành** (sau 01/07/2025). `_id` = mã chính thức (`"01"`, mã xã 5 số). `searchName` không dấu. Index 2dsphere `geo_boundaries_geometry` |
| | `legacy_boundaries` | Đơn vị trước 2025, `_id` = `"OLD-<mã>"`, `mergedIntoCode` trỏ đơn vị mới |
| | `meteorological_zones` | Vùng khí tượng, `regionCodes` = danh sách tỉnh thuộc vùng |
| Địa danh | `landmarks` | Địa danh cho tìm kiếm trên bản đồ, service1 seed từ `geo/landmarks.json` (ghi đè mỗi lần khởi động). `_id` = slug (`"ho-hoan-kiem"`), `searchName` không dấu. Index 2dsphere `geo_landmarks_location`, `ix_landmarks_search` |
| Nguồn | `weather_data_sources` | `_id` = mã nguồn (`OPEN_METEO`...). Job của service1 / service2 cập nhật `status` (`ACTIVE` / `ERROR`) + `lastSyncAt` sau mỗi lượt; nguồn quản trị viên đặt `INACTIVE` thì job định kỳ bỏ lượt và job không bao giờ đổi trạng thái đó |
| | `ai_model_versions` | Phiên bản mô hình AI, unique `(name, version)` |
| | `raw_weather_ingestions` | Dữ liệu thô thu về, trạng thái xử lý; tự xóa sau 90 ngày (TTL `collectedAt`) |
| Bản đồ | `weather_layer_configs` | `_id` = `temp`/`cloud`/`wind`/`rain`/`humidity`/`pressure`/`visibility`/`uv`/`dewPoint`/`gusts`/`thunder`/`feelsLike`; `stops` = `[[giá trị, "#màu"]]`, `ticks` cho chú giải; `active: false` ẩn lớp khỏi `/map/config` và `/map/weather` (400 `weather.layer.invalid`) |
| | `region_weather_current` | Bản mới nhất của mỗi vùng, `_id` = regionCode |
| | `grid_points` | Điểm lưới, `_id` = `"<lat>,<lon>"`, 2dsphere |
| | `weather_grid_data` | **Time-series** (`observedAt`, `meta.gridId`), tự xóa sau 365 ngày (service1 `app.retention.weather-grid-data`); service1 ghi giá trị giờ hiện tại của dự báo lưới mỗi 3 giờ |
| | `weather_grid_forecast` | Dự báo 48 giờ theo giờ của điểm lưới (`pointId` = `"<lat>,<lon>"`, `kind` `GRID`) và 34 điểm tỉnh (`pointId` = mã tỉnh, `kind` `PROVINCE`), 16 biến (gió km/h, khí áp hPa MSL, tầm nhìn km); service1 upsert theo `ux_grid_forecast_point_time` (`pointId`, `time`) mỗi 3 giờ; `ttl_grid_forecast_time` xóa khi giờ dự báo đã qua 1 ngày; `ix_grid_forecast_issued` |
| Biển, bão, lũ | `marine_forecasts` | Dự báo biển (Open-Meteo Marine) của một điểm, `_id` = mã điểm (`coast-<mã tỉnh>`, `hoang-sa`, `truong-sa`...), `kind` `COAST` / `SEA`, `hourly[]` (sóng, sóng gió, sóng lừng, nhiệt độ nước, dòng chảy m/s, mực nước) + `daily[]`; ghi đè mỗi 3 giờ; `ix_marine_province`, `ttl_marine_issued` (2 ngày) |
| | `tropical_cyclones` | Bão / áp thấp nhiệt đới từ GDACS, `_id` = eventid; `category` thang Việt Nam, `position`, `track[]` (kèm `distanceKm`, `inEastSea`, `regionCodes` cho cảnh báo), `cone` (GeoJSON); ghi đè mỗi 30 phút; `ttl_storm_updated` (60 ngày) |
| | `river_stations` | Trạm sông, `_id` = mã trạm, `location` = ô GloFAS đã dò (2dsphere `geo_river_station_location`), `thresholds` { `p50`, `p90`, `p98` (m³/s), `from`, `to`, `days`, `computedAt` } tính một lần từ 3 năm lưu lượng; `ix_river_station_province` |
| | `river_discharge` | Lưu lượng theo ngày của một trạm (7 ngày qua + 30 ngày tới; `discharge`, `dischargeMax`, `dischargeMin` của tổ hợp), `_id` = mã trạm, ghi đè hằng ngày; `ix_river_discharge_province`, `ttl_river_discharge_issued` (7 ngày) |
| Tin thời tiết | `news_articles` | Bài báo điện tử về thời tiết đọc từ RSS (service1), `_id` = UUID theo đường dẫn bài; chỉ `source`, `title`, `summary`, `link`, `imageUrl`, `publishedAt`, `fetchedAt` (không có toàn văn); `ttl_news_published` (7 ngày) |
| Dự báo | `hourly_forecasts`, `daily_forecasts` | Unique theo (vùng, thời điểm, `issuedAt`, nguồn/mô hình). `AI_MODEL` bắt buộc `modelVersionId`, `EXTERNAL_API` bắt buộc `sourceCode`. `metricsVersion` (int): 2 = `pressure` là áp suất mực nước biển, thiếu = phiên bản 1. Chỉ service2 ghi (dự báo Open-Meteo `EXTERNAL_API` / `OPEN_METEO`); cảnh báo `/api/v1/map/advisories` của service1 đọc qua API service2 `GET /api/v1/forecast/hourly`, không ghi collection này |
| | `observed_weather_history` | **Time-series** (`meta.regionCode`, `meta.granularity`), giữ lâu dài |
| Mô phỏng | `simulation_scenarios` | `customAreas` nhúng (polygon + tham số), index 2dsphere `geo_scenarios_areas` |
| | `simulation_sessions`, `simulation_results`, `simulation_evaluations` | Lượt chạy, kết quả theo giờ/vùng, sai số so với thực đo |
| | `export_jobs` | Xuất XLSX/CSV |
| Người dùng | `user_preferences` | `_id` = userId (chuỗi), `watchedRegionCodes` nhúng (địa điểm yêu thích: mã tỉnh), `commuteWindows` = `[{ start: "HH:mm", end: "HH:mm" }]` (giờ đi làm / tan làm), `defaultRegionCode` (vị trí mặc định), `notifications` = phần chung của cài đặt thông báo (`enabled`, `scope` `FAVORITES` \| `DEFAULT`, `minLevel` `INFO` \| `WARNING` \| `DANGER`, `quietHours { enabled, start, end }`, `createdAt` = lần lưu đầu, `updatedAt`). `tempUnit` `C` \| `F`, `windUnit` `kmh` \| `ms`, `language` `vi` \| `en`, `themeMode` `auto` \| `light` \| `dark` (tùy chọn cá nhân UC6.4). service1 chỉ `$set` `watchedRegionCodes`, `commuteWindows` (`/api/v1/geo/favorites`), `notifications`, `defaultRegionCode` (`PUT /api/v1/notifications/settings`), `defaultRegionCode` / `tempUnit` / `windUnit` / `language` / `themeMode` (`PUT /api/v1/preferences`) và `updatedAt` |
| | `user_location_contexts` | Vị trí gần nhất (user hoặc khách theo `sessionId`), tự xóa sau 30 ngày |
| | `user_search_histories` | Lịch sử tìm kiếm, tự xóa sau 180 ngày |
| Thông báo | `notification_settings` | Bật / tắt từng loại (`SEVERE_WEATHER`, `TEMPERATURE_ALERT`, `RAIN_ALERT`, `DAILY_SUMMARY`, `SYSTEM`; `SIMULATION` giữ chỗ): mỗi (`userId`, `notificationType`, `channel` `IN_APP`, `regionCode` null) một dòng, unique `ux_notify_setting`; chưa có dòng thì dùng mặc định `app.notification.defaults` của service1 |
| | `notification_events` | Sự kiện dùng chung (một cảnh báo của một tỉnh trong một ngày, mưa giờ đi làm, bản tin sáng, thông báo hệ thống): `dedupeKey` (unique partial `ux_events_dedupe`: `ADVISORY:<loại>:<tỉnh>:<ngày>:<level>`, `RAIN:<tỉnh>:<ngày>:<HH:mm-HH:mm>`, `DAILY:<tỉnh>:<ngày>`, `SYSTEM:<uuid>`), `title` / `content` tiếng Việt, `messageKey` + `params` để dịch, `audience` `ALL` \| `REGION`, `link`, `createdBy`, `expiresAt` (TTL `ttl_events_expires`); index `ix_events_type_time`, `ix_events_region_time` |
| | `user_notifications` | Thông báo của từng người: unique (`userId`, `eventId`) `ux_user_notification`, `isRead`, `readAt`, `deleted` (ẩn khỏi danh sách), `type` / `eventCreatedAt` / `expiresAt` chép từ sự kiện (TTL `ttl_user_notifications_expires`); index `ix_unread`, `ix_user_notifications_list` |
| | `user_devices` | Thiết bị nhận thông báo đẩy (app mobile, FCM): `token` unique `ux_devices_token`, `userId`, `platform` `ANDROID` \| `IOS` \| `WEB`, `locale`, `appVersion`, `createdAt`, `lastSeenAt` (TTL `ttl_devices_last_seen`: 60 ngày không mở app thì xóa); index `ix_devices_user` |
| Chatbot | `chat_conversations` | Hội thoại của người dùng (`userId`, `title`) và ngữ cảnh lượt trước (`lastIntent`, `lastTimeScope`, `lastRegionCode`...); tự xóa sau 7 ngày kể từ tin nhắn cuối (`ttl_chat_conv_updated`) |
| | `chat_messages` | Tin nhắn (`conversationId`, `role` `USER` \| `ASSISTANT`, `content`, `intent`, `pendingAction` = thẻ mô phỏng chờ xác nhận); tự xóa sau 7 ngày (`ttl_chat_msg_created`) |
| Hệ thống | `audit_logs` | Nhật ký thao tác |
| | `job_locks` | Khóa lượt chạy job của service1 (thời tiết tỉnh, dự báo lưới, cảnh báo, biển, bão, lũ, ngưỡng lũ) và service2 (quan trắc), kể cả lượt chạy tay qua `/internal/jobs` (`<nguồn>:MANUAL`) (`_id` = `"<job>:<mốc bắt đầu lượt>"`, chỉ instance chèn được mới chạy lượt đó), tự xóa sau 2 ngày (`ttl_job_locks`) |

Time-series của MongoDB **không hỗ trợ validator**, nên `weather_grid_data` và `observed_weather_history` không có
`$jsonSchema`; cấu trúc ghi trong comment của `02_init_weather_db.js`. MongoDB tự tạo thêm index `meta_1_observedAt_1`.

`METRICS` (sub-document `metrics` của `region_weather_current`, `weather_grid_forecast`, `hourly_forecasts`, `daily_forecasts`,
`simulation_results`) liệt kê mọi tên trường đang dùng để làm tài liệu (số: `temp`, `feelsLike`, `humidity`, `dewPoint`, `pressure`,
`visibility`, `cape`... và các trường theo giờ / ngày của service2; `thunderRisk` `NONE|LOW|MODERATE|HIGH|VERY_HIGH`, `moonPhaseKey`,
`sunrise` / `sunset` kiểu date) nhưng không chặn trường khác. Đơn vị theo service ghi: service1 gió km/h, tầm nhìn km; service2 gió
m/s, tầm nhìn m.

## Dữ liệu cho huấn luyện AI

Các collection sau được giữ lại để huấn luyện / đánh giá mô hình (`ai-training/training/data/export_mongo.py`):

| Collection | Nội dung | Thời gian giữ |
|---|---|---|
| `forecast_archive` | service2 lưu chuỗi dự báo Open-Meteo theo giờ của 34 tỉnh: mỗi lượt nạp thành công một document `(regionCode, issuedAt)` (`ux_archive_region_issue`, thêm `ix_archive_region_start`), ghi **trước** khi lượt cũ bị xóa khỏi `hourly_forecasts`. `series.<chỉ số>[i]` là giá trị tại `startTime + i` giờ (`startTime` = `issuedAt` làm tròn xuống giờ, tối đa 72 giờ - `app.forecast.archive.max-lead-hours`), chỉ số `temp`, `humidity`, `precipitation`, `windSpeed`, `pressure`, `cloudCover`, `dewPoint`, `windDirection`, `windGusts`, `weatherCode`; đơn vị giống `hourly_forecasts.metrics` (gió m/s, áp suất mực biển hPa), giờ thiếu là `null` | Vĩnh viễn (ước lượng ~0,8 GB/năm); đặt `app.forecast.archive.retention` thì service2 tạo TTL `ttl_archive_created` theo `createdAt` (bỏ cấu hình thì index bị xóa) |
| `observed_weather_history` | Quan trắc thực tế theo giờ (Open-Meteo Archive / ERA5) của 34 tỉnh, `meta.sourceCode = OPEN_METEO_ARCHIVE` (bản ghi cũ mang `OPEN_METEO`, vẫn được đọc), dùng để so dự báo với thực đo theo thời hạn dự báo và đánh giá mô phỏng | Lâu dài (không TTL) |
| `weather_grid_data` | Giá trị giờ hiện tại của 139 điểm lưới (service1, mỗi 3 giờ): 139 × 8 lượt/ngày × 365 ngày × ~230 byte ≈ 93 MB/năm trước nén | 365 ngày (`app.retention.weather-grid-data` của service1) |
| `raw_weather_ingestions` | Nhật ký thu thập: mỗi lượt job quan trắc (`OPEN_METEO_ARCHIVE`, `dataType` `TABLE`), mỗi cửa sổ 15 phút nạp dự báo của service2 (`OPEN_METEO`, `JSON`, đếm số lượt / lỗi / số đã lưu trữ) và mỗi lượt job của service1 | Lâu dài |

## Ánh xạ từ SQL Server / ERD cũ

Tên trường chuyển từ `snake_case` sang `camelCase` (`full_name → fullName`, `region_id → regionCode`...). Khóa số tự tăng
bỏ, thay bằng `ObjectId` hoặc mã tự nhiên. Các bảng sau được gộp/đổi cách lưu:

| SQL Server | MongoDB | Lý do |
|---|---|---|
| `user_roles` | `users.roles[]` | Mỗi user chỉ vài vai trò, luôn đọc cùng user khi tạo JWT. Không cần join |
| `custom_drawn_areas` | `simulation_scenarios.customAreas[]` | Vùng vẽ chỉ thuộc 1 kịch bản, luôn đọc/ghi cùng nhau. Vẫn truy vấn không gian được nhờ 2dsphere trên `customAreas.polygon` |
| `boundary_zone_mappings` | `meteorological_zones.regionCodes[]` | Quan hệ nhiều-nhiều nhỏ và ít đổi; index multikey `ix_zones_regions` tra được cả 2 chiều |
| `user_watched_locations` | `user_preferences.watchedRegionCodes[]` | Danh sách ngắn, luôn đọc cùng tùy chọn |
| `grid_points` + `weather_grid_data` | `grid_points` + time-series `weather_grid_data` | Giữ tách: điểm lưới cố định (có 2dsphere), số liệu theo thời gian lưu time-series (nén tốt, TTL 365 ngày) |
| `observed_weather_history` | time-series | Dữ liệu theo thời gian, truy vấn theo vùng + khoảng thời gian |
| `administrative_boundaries` (có `effective_from/to`) + `boundary_merge_mappings` | `administrative_boundaries` (chỉ hiện hành) + `legacy_boundaries` | Sáp nhập 2025 **dùng lại mã** (vd. `24`: Bắc Giang cũ, Bắc Ninh mới) nên không thể dùng mã làm `_id` cho cả cũ lẫn mới. Tách riêng: bản hiện hành có `_id` = mã, bản cũ `_id` = `OLD-<mã>` và `mergedIntoCode`. `mergedFrom` ghi tên các tỉnh cũ đã gộp |
| `region_weather_current.data_source_id`, FK sang `weather_data_sources` | `sourceCode` (chuỗi) | Tham chiếu bằng mã nguồn cho dễ đọc; MongoDB không có FK |
| Cột JSON `NVARCHAR(MAX)` + `ISJSON` | Object nhúng (`metrics`, `config`, `adjustedParams`...) | Lưu và truy vấn trực tiếp |
| `GEOMETRY` SRID 4326 | GeoJSON + index `2dsphere` | |
| Filtered unique index email/phone | Unique index với `partialFilterExpression: { $type: "string" }` | Cho phép nhiều user không có email/SĐT |
| CHECK enum | `enum` trong `$jsonSchema` | |
| `simulation_evaluations.error` (cột tính toán) | Trường `error` do service ghi | MongoDB không có cột tính toán |
