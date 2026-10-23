# service1 – Bản đồ, địa lý, cảnh báo, thông báo, tùy chọn người dùng

Port 8081, Eureka `SERVICE1`, MongoDB `weather_db` (`WEATHER_MONGODB_URI`). Mô tả chi tiết các API bản đồ / thời tiết / biển /
bão / lũ / cảnh báo / thông báo và hạn mức Open-Meteo: README gốc của repo (mục "service1: ..."). File này ghi phần xác thực,
tùy chọn cá nhân (UC6.4), job đồng bộ nội bộ và thời gian giữ dữ liệu.

## Xác thực

service1 tự giải mã access token (`Authorization: Bearer ...`) bằng `security-common` (`jwt.secret` = `JWT_SECRET`, cùng issuer
với authen-service); **không** đọc header `X-User-Id` / `X-User-Roles` (client gửi lên cũng bị bỏ qua). Cấu hình:
`config/SecurityConfig`, người dùng hiện tại lấy qua `@AuthenticationPrincipal JwtUserPrincipal` + `util/CurrentUserUtils`.

| Đường dẫn | Quyền |
|---|---|
| `/api/v1/map/**`, `/api/v1/geo/**` (trừ favorites), actuator | public, token tùy chọn (token hợp lệ thì dùng định danh: khung giờ đi làm đã lưu, vị trí của tôi theo user) |
| `/api/v1/geo/favorites/**`, `/api/v1/notifications/**`, `/api/v1/preferences/**` | bắt buộc đăng nhập |
| `/api/v1/notifications/broadcast`, `/api/v1/notifications/broadcasts` | ADMIN |
| `/internal/**` | ADMIN (service-to-service, gateway không định tuyến) |

Lỗi (`ApiResponse`, message theo `Accept-Language`): thiếu / sai token -> 401 `error.unauthorized`; token hết hạn -> 403
`auth.token.expired` (client làm mới token rồi gọi lại); sai vai trò -> 401 `error.forbidden` (403 chỉ dành cho token hết hạn). Khách (chưa đăng nhập) vẫn dùng
`X-Session-Id` cho `POST /api/v1/geo/my-location`.

## Tùy chọn cá nhân (UC6.4) – `/api/v1/preferences`

Lưu ở `user_preferences` (`_id` = userId): `defaultRegionCode`, `tempUnit`, `windUnit`, `language`, `themeMode`, `updatedAt`.
Không đụng tới địa điểm yêu thích, giờ đi làm, cài đặt thông báo (cùng document, các API riêng).

| Method | Kết quả |
|---|---|
| `GET` | `{ defaultRegion: { code, name, lat, lon } \| null, tempUnit, windUnit, language, themeMode, updatedAt }`; trường null = chưa lưu trên server (FE dùng giá trị cục bộ). |
| `PUT` | Cập nhật từng phần `{ defaultRegionCode?, tempUnit?, windUnit?, language?, themeMode? }` (null / không gửi = giữ nguyên), trả cùng dạng GET. |

Giá trị hợp lệ (trùng FE, `constant/PreferenceValues`): `tempUnit` C \| F, `windUnit` kmh \| ms, `language` vi \| en, `themeMode`
auto \| light \| dark, `defaultRegionCode` mã một trong 34 tỉnh. Lỗi 400: `preferences.tempUnit.invalid`,
`preferences.windUnit.invalid`, `preferences.language.invalid`, `preferences.themeMode.invalid`,
`preferences.defaultRegion.invalid`, `preferences.empty`. `PUT /api/v1/notifications/settings` ghi cùng trường `defaultRegionCode`.

## Job đồng bộ nội bộ – `/internal/jobs` (ADMIN)

simulation-service gọi qua Eureka (`lb://SERVICE1`, chuyển tiếp header `Authorization`) khi quản trị viên bấm "Đồng bộ ngay".

| Method | Path | Kết quả |
|---|---|---|
| `GET` | `/internal/jobs` | `[{ sourceCode, jobName, cron }]` – mỗi job một dòng |
| `POST` | `/internal/jobs/{sourceCode}/run` | 202 `{ sourceCode, started }`; nguồn lạ -> 404 `job.source.unknown`; hàng đợi đầy -> 503 `job.busy` |

| sourceCode | Job (cron) |
|---|---|
| `OPEN_METEO` | `PROVINCE_CURRENT` (`app.weather.province-cron`), `GRID_FORECAST` (`app.weather.grid-forecast-cron`) |
| `OPEN_METEO_MARINE` | `MARINE_FORECAST` (`app.marine.cron`) |
| `OPEN_METEO_FLOOD` | `FLOOD_DISCHARGE` (`app.flood.cron`), `FLOOD_THRESHOLDS` (`app.flood.threshold-cron`) |
| `GDACS` | `STORM_TRACKS` (`app.storm.cron`) |

Chạy nền trên executor `weatherTaskExecutor`, cùng hành vi với lịch định kỳ (job biển / bão / lũ xong thì đánh giá lại cảnh báo
và sinh thông báo). Mỗi nguồn chỉ một lượt chạy tay trong `app.jobs.manual-cooldown` (mặc định 2 phút) trên mọi instance
(khóa `job_locks` `<sourceCode>:MANUAL`); lượt thứ hai trong khoảng đó trả `started: false`.

**Nguồn INACTIVE**: job định kỳ (và lượt nạp khi khởi động) của nguồn có `weather_data_sources.status = INACTIVE` bỏ lượt (log
INFO, không giành khóa, không ghi gì). Chạy tay vẫn được phép. Sau mỗi lượt, job cập nhật `lastSyncAt` / `status` (ACTIVE / ERROR)
nhưng **không bao giờ** đổi một nguồn INACTIVE sang trạng thái khác.

## Thời gian giữ dữ liệu – `app.retention.*`

TTL của các collection / index service1 tạo (`config/MongoIndexInitializer`); đổi giá trị thì lần khởi động sau cập nhật bằng
`collMod`. Phải khớp `database/mongodb/02_init_weather_db.js`.

| Khóa | Mặc định | Collection |
|---|---|---|
| `weather-grid-data` | `365d` | `weather_grid_data` (time-series giá trị giờ hiện tại của 139 điểm lưới; ≈ 93 MB/năm trước nén, dữ liệu huấn luyện AI) |
| `user-location-contexts` | `30d` | `user_location_contexts` |
| `job-locks` | `2d` | `job_locks` |
| `weather-grid-forecast` | `1d` | `weather_grid_forecast` (sau giờ dự báo) |
| `marine-forecasts` | `2d` | `marine_forecasts` |
| `tropical-cyclones` | `60d` | `tropical_cyclones` |
| `river-discharge` | `7d` | `river_discharge` |

## Test

`mvn -q -B clean test -pl service1` – cần MongoDB `localhost:27017` (DB tạm `wf_test_s1_<random>`, tự xóa). Access token của test
ký bằng `jwt.secret` mặc định (`support/AbstractIntegrationTest#bearer`).
