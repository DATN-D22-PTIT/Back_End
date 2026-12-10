# simulation-service – Mô phỏng thời tiết & Dữ liệu / Model AI

Service Spring Boot (cổng **8085**, Eureka `SIMULATION-SERVICE`, `spring.application.name: simulation-service`) phụ trách:

- **Module 3 – Mô phỏng kịch bản thời tiết** (`/api/v1/simulation/**`): tham số điều chỉnh, giới hạn, vùng khí hậu, baseline,
  kịch bản (UC3.1, UC3.6), chạy mô phỏng qua **ai-engine** (Python FastAPI), phiên đã lưu (UC3.4), kết quả theo giờ / theo tỉnh
  (UC3.3), đánh giá với quan trắc thực tế (UC3.5).
- **Module 5 – Dữ liệu & mô hình AI** (`/api/v1/data/**`): dữ liệu thu thập (UC5.1/5.2), tra cứu quan trắc (UC5.2), xuất Excel
  (UC5.3), phiên bản model AI (UC5.4), nguồn dữ liệu và đồng bộ ngay (UC5.5).

Không có model "baseline" / dự phòng: khi chưa triển khai model `SIMULATION` thì không chạy được mô phỏng (409
`simulation.model.unavailable`).

## 1. Chạy

```bash
# Cần MongoDB (weather_db), service-registry (8761), config-service (8888) - hoặc chạy độc lập:
mvn -pl simulation-service spring-boot:run \
  -Dspring-boot.run.arguments="--spring.cloud.config.enabled=false --eureka.client.enabled=false"
```

IntelliJ: cấu hình `.run/simulation_service.run.xml` (`-Djava.net.preferIPv4Stack=true`). Qua api-gateway (8080) các đường dẫn
`/api/v1/simulation/**` và `/api/v1/data/**` đều cần token. `/internal/**` của service1 / service2 không đi qua gateway.

Biến môi trường: `WEATHER_MONGODB_URI` (mặc định `mongodb://localhost:27017/weather_db`), `JWT_SECRET`, `EUREKA_URL`,
`CONFIG_SERVER_URL`, `AI_ENGINE_URL` (mặc định `http://localhost:8090`), `AI_ENGINE_API_KEY` (rỗng = không gửi `X-Api-Key`),
`EXPORTS_DIR` (mặc định `~/weathertwin/exports`), `EXPORTS_TIMEZONE` (mặc định `Asia/Ho_Chi_Minh`).

## 2. Phân quyền

| Đường dẫn | Vai trò |
|---|---|
| `/api/v1/simulation/**` | `RESEARCHER`, `ADMIN` |
| `/api/v1/data/exports/**` | `RESEARCHER`, `ADMIN` (đọc và tạo) |
| `GET /api/v1/data/**` còn lại | `RESEARCHER`, `ADMIN` |
| `POST/PUT/DELETE /api/v1/data/**` còn lại | `ADMIN` |

Thiếu / sai token → 401 `error.unauthorized`; token hết hạn → 403 `auth.token.expired`; sai vai trò → 401 `error.forbidden` (403 chỉ dành cho token hết hạn).
Kịch bản / phiên / yêu cầu xuất: chỉ chủ sở hữu hoặc `ADMIN` (khác → 401 `error.forbidden`); `all=true` chỉ cho `ADMIN`.

Mọi response bọc trong `ApiResponse` (`{success, code, message, data}`), thời gian ISO-8601 UTC, trang dạng
`{items, page, size, total}` (page từ 0, size mặc định 20, tối đa 100). Chỉ số: `temp` °C, `humidity` %, `precipitation` mm/h,
`windSpeed` **m/s** (không đổi đơn vị ở BE), `pressure` hPa (mực biển), `cloudCover` %.

## 3. API – Module 3 (`/api/v1/simulation`)

| Method | Đường dẫn | Mô tả |
|---|---|---|
| GET | `/params` | Tham số `[{key, unit, kind: DELTA\|PERCENT, min, max, step, defaultValue}]` (từ `app.simulation.params`) |
| GET | `/limits` | `{maxHours, maxPastDays, maxFutureDays, maxRegions}` (72, 7, 7, 34) |
| GET | `/zones` | 7 vùng khí hậu `[{code, name, description, regionCodes}]` (B1–B4, N1–N3) |
| GET | `/baseline?regionCodes=01,79&start=<iso>&hours=24` | Baseline theo giờ `[{regionCode, regionName, hours: [{time, source, temp, …}]}]` |
| GET | `/availability?modelVersionId=` | `{available, reason: null\|NO_MODEL\|ENGINE_DOWN\|MODEL_NOT_LOADED, model, engineReachable}` |
| POST | `/scenarios` | Tạo kịch bản (201) |
| GET | `/scenarios?page&size&all` | Kịch bản của mình (`all=true`: ADMIN) |
| GET / PUT / DELETE | `/scenarios/{id}` | Xem / sửa (cùng body) / xóa (xóa cả phiên, kết quả, đánh giá) |
| POST | `/scenarios/{id}/runs` | Chạy: 202 + phiên `QUEUED`; 409 `simulation.model.unavailable`; 503 `simulation.engine.unavailable` / `simulation.queue.full` |
| GET | `/events` | Đợt thời tiết có thật: `{strength: {min, max}, items: [{id, type: COLD_SURGE, start, end, hours}]}`; 503 `simulation.engine.unavailable` |
| POST | `/events/{id}/runs` | `{strength, name?, modelVersionId?, note?}` → 202 + phiên `QUEUED`; 404 `simulation.event.notFound`; 400 `simulation.event.strength.outOfRange`; 409 / 503 như trên |
| GET | `/sessions?scenarioId&status&page&size&all` | Phiên đã lưu |
| GET / DELETE | `/sessions/{id}` | Chi tiết (tiến độ `progress` 0–100) / xóa |
| PUT | `/sessions/{id}/note` | `{note}` |
| GET | `/sessions/{id}/timeline` | `[time…]` các giờ có kết quả |
| GET | `/sessions/{id}/results?time=<iso>` | `[{regionCode, regionName, baseline: {…}, predicted: {…}, baselineSource}]` |
| GET | `/sessions/{id}/results/{regionCode}` | `{regionCode, regionName, hours: [{time, baseline, predicted, baselineSource}]}` |
| GET | `/sessions/{id}/severe-cold` | Rét hại theo ngày (trung bình ngày < 13 °C, QĐ 18/2021), chỉ ngày giờ Việt Nam đủ 24 giờ: `{thresholdCelsius, days: [{date, baselineCount, predictedCount, regions: [{regionCode, regionName, baselineMean, predictedMean, baselineSevere, predictedSevere}]}]}` |
| POST | `/sessions/{id}/evaluation` | So với quan trắc: `{evaluatedAt, coverage, metrics: [{metricType, mae, rmse, bias, n, baselineMae, baselineRmse, baselineBias, baselineN}], byRegion}`; 409 `simulation.evaluation.no_observations` |
| GET | `/sessions/{id}/evaluation` | Tóm tắt đã lưu (404 `simulation.evaluation.notFound`) |

Body kịch bản:

```json
{"name": "Nắng nóng ĐBBB", "description": "…",
 "area": {"type": "PROVINCE|ZONE|CUSTOM", "regionCode": "01", "zoneCode": "B3",
          "customAreas": [{"name": "Vùng A", "polygon": {"type": "Polygon", "coordinates": [[[105.8,20.6],[106.5,20.6],[106.5,20.9],[105.8,20.6]]]},
                           "adjustedParams": {"temperature": 3}}]},
 "period": {"start": "2026-10-20T03:00:00Z", "hours": 24},
 "adjustedParams": {"temperature": 2, "humidity": -10, "precipitation": 30, "windSpeed": 0, "pressure": 0, "cloudCover": 0}}
```

- Tham số ngoài khoảng → 400 `simulation.param.outOfRange`; khóa lạ → `simulation.param.unknown`; giờ ngoài `[1, maxHours]`,
  bắt đầu sớm hơn `maxPastDays` / kết thúc muộn hơn `maxFutureDays` → `simulation.period.*`.
- CUSTOM: polygon được chuẩn hóa (tự khép vòng), `affectedRegionCodes` = các tỉnh có ranh giới giao polygon (`$geoIntersects` trên
  `administrative_boundaries`, cấp PROVINCE); không giao tỉnh nào → 400 `simulation.area.empty`. Phản hồi có `regionCodes` = các
  tỉnh kịch bản bao phủ.

**Đợt thời tiết có thật** (10/12): người dùng chọn một đợt không khí lạnh đã xảy ra và độ mạnh của khối không khí phía Bắc
(`strength`: 1 = như thật, 0 = không có, tối đa 1,5). Chạy một đợt tạo kịch bản có `event: {eventId, type, strength}` (không có vùng /
thông số; dùng lại kịch bản cũ nếu cùng đợt, cùng độ mạnh, cùng người; không sửa được → 400 `simulation.event.notEditable`; chưa chạy
được thì không để lại kịch bản). Khác kịch bản tự đặt:
- `baseline` = **diễn biến thực tế** (chỉ `observed_weather_history`), không phải dự báo;
- `predicted` = thực tế + ảnh hưởng của việc đổi độ mạnh. Riêng `strength = 1` không đổi gì nên `predicted` = bản model tự tái hiện đợt;
- mỗi giờ có thêm `replay` = bản model tự tái hiện (`null` ở phiên khác); đánh giá (`/evaluation`) chấm `replay` với thực tế vì kịch bản
  cố ý khác thực tế. Bản đồ ERA5 lúc bắt đầu đã lệch sẵn so với Open-Meteo ở vài tỉnh (Khánh Hòa +5,2…+5,9 °C, Tuyên Quang
  +1,6…+4,4 °C ở giờ đầu của 3 đợt), nên sai số `replay` không hoàn toàn do model.

**Baseline** (từng giờ, từng tỉnh, chỉ đọc weather_db): lượt phát hành mới nhất trong `hourly_forecasts` (`EXTERNAL_API` /
`OPEN_METEO`) → `forecast_archive` (bản mới nhất phủ giờ đó) → `observed_weather_history` (HOURLY). Không có → `source` và mọi chỉ
số `null`. Baseline đã dùng khi chạy được lưu vào từng `simulation_results` (`baselineMetrics`, `baselineSource`) nên kết quả ổn định.

**Đánh giá**: chỉ các giờ ≤ hiện tại, so với `observed_weather_history` (HOURLY, `meta.regionCode`; xã / phường dùng tỉnh cha);
mỗi cặp ghi một bản `simulation_evaluations` (error = dự đoán − thực tế); đánh giá lại thay toàn bộ bản cũ.
Cùng các cặp đó còn tính sai số của **dự báo gốc** (baseline đã lưu khi chạy): `baselineValue`, `baselineError` = baseline −
thực tế, chỉ khi `baselineSource` là `FORECAST` / `FORECAST_ARCHIVE` (baseline lấy từ quan trắc thì không phải dự báo, bỏ qua);
`baselineMae` / `baselineRmse` / `baselineBias` tính trên `baselineN` cặp đó (null khi `baselineN = 0`). Dùng để trả lời
"mô phỏng có sát thực tế hơn dự báo gốc không". Lưu ý: "thực tế" là `observed_weather_history` = Open-Meteo Archive (số liệu
mô hình / tái phân tích), không phải số đo trạm; với các giờ gần đây, số liệu này gần trùng dự báo (job quan trắc của service2
ghi đè từ 2 ngày trước tới hết hôm nay).

## 4. API – Module 5 (`/api/v1/data`)

| Method | Đường dẫn | Mô tả |
|---|---|---|
| GET | `/ingestions?from&to&regionCode&sourceCode&status&dataType&page&size` | Lượt thu thập (mới nhất trước) |
| GET | `/ingestions/summary?from&to` | `{total, byStatus, bySource: [{sourceCode, sourceName, total, failed, lastCollectedAt}]}` |
| GET | `/observations?regionCode&from&to&granularity=HOURLY\|DAILY&sort=asc\|desc&page&size` | Quan trắc; tối đa 31 ngày / lần (`data.range.tooLarge`) |
| POST | `/exports` | `{dataset: OBSERVATIONS\|INGESTIONS\|SIMULATION_RESULTS, regionCodes?, from?, to?, metrics?, sessionId?}` → 202 job `PENDING` |
| GET | `/exports?page&size&all` | Yêu cầu xuất của mình (`all=true`: ADMIN) |
| GET | `/exports/{id}` | `{id, dataset, status, filterCriteria, requestedBy, requestedByName, rowCount, truncated, fileName, expiresAt, …}` |
| GET | `/exports/{id}/download` | File .xlsx, `Content-Disposition: attachment; filename="weathertwin-<dataset>-<yyyyMMdd-HHmm>.xlsx"`; 409 `data.export.not_ready` |
| GET | `/sources` | `[{code, name, type, connectionMethod, endpointUrl, coverageArea, config, status, lastSyncAt, syncSupported, lastIngestion}]` |
| GET | `/sources/{code}` | Chi tiết |
| POST | `/sources` | ADMIN, mã `^[A-Z0-9_]+$` không trùng (409 `data.source.duplicate`) |
| PUT | `/sources/{code}` | ADMIN: name, type, connectionMethod, endpointUrl, coverageArea, config (không đụng status / lastSyncAt) |
| PUT | `/sources/{code}/status` | ADMIN `{status: ACTIVE\|INACTIVE}` (job của nguồn INACTIVE bỏ qua lượt chạy theo lịch) |
| POST | `/sources/{code}/sync` | ADMIN: 202 `{sourceCode, started, service}`; 409 `data.source.sync_unsupported`; 503 `data.source.sync_failed` |
| DELETE | `/sources/{code}` | ADMIN, chỉ nguồn không có job và chưa có lượt thu thập (409 `data.source.in_use`) |
| GET | `/models?purpose&status` | Model AI kèm `loaded` (đang được ai-engine nạp) |
| GET | `/models/engine` | `{reachable, version, loadedModels: [{id, name, version, purpose}], checkedAt}` |
| GET | `/models/{id}` | Chi tiết |
| POST | `/models` | ADMIN `{name, version, purpose, framework?, artifactPath, metrics?, changelog?, trainingInfo?}` → `DRAFT` (409 `data.model.duplicate`); `purpose` chỉ nhận `SIMULATION` (hệ thống không dùng AI để dự báo) |
| PUT | `/models/{id}` | ADMIN; bản `DEPLOYED` không đổi artifactPath / purpose (409 `data.model.artifact_locked`) |
| PUT | `/models/{id}/status` | ADMIN `{status: TESTING\|DEPLOYED\|RETIRED}`; DEPLOYED đặt `deployedAt`, bản DEPLOYED cũ cùng purpose → RETIRED, rồi gọi `POST /v1/models/reload` của ai-engine (không bắt buộc thành công) |
| DELETE | `/models/{id}` | ADMIN, chỉ DRAFT / RETIRED chưa được phiên nào dùng |

**Xuất Excel**: Apache POI SXSSF (ghi luồng), dòng tiêu đề theo `Accept-Language` lúc tạo yêu cầu (vi / en), cố định dòng tiêu đề,
bật auto filter, ô thời gian định dạng `yyyy-mm-dd hh:mm` theo `app.exports.timezone`. Tối đa `app.exports.max-rows` dòng (vượt →
`truncated=true`). File quá `app.exports.retention` (mặc định 7 ngày) bị xóa, job → `EXPIRED` (lịch `app.exports.cleanup-cron`).

**Đồng bộ ngay**: `app.jobs.owners` ánh xạ nguồn → service sở hữu job: `OPEN_METEO`, `OPEN_METEO_MARINE`, `OPEN_METEO_FLOOD`,
`GDACS` → `service1`; `OPEN_METEO_ARCHIVE` → `service2` (`RAINVIEWER` và nguồn tự thêm: `syncSupported=false`). Gọi
`POST http://<service>/internal/jobs/{code}/run` qua Eureka (`@LoadBalanced RestClient`), chuyển tiếp header `Authorization` của
ADMIN. Service sở hữu trả 404 → 409 `data.source.sync_unsupported`; không chạy / lỗi → 503 `data.source.sync_failed`.

## 5. ai-engine cắm vào thế nào

```
FE ──► api-gateway ──► simulation-service ──(REST, app.ai-engine.base-url)──► ai-engine (FastAPI :8090)
                              │                                                   │
                              └──────── MongoDB weather_db ◄──────────────────────┘ (ai_model_versions DEPLOYED)
```

1. Huấn luyện + export artifact (xem `ai-engine/README.md`), chép thư mục artifact (có `model.json`) lên máy chạy ai-engine.
2. Trang "Dữ liệu & AI" → Model AI → đăng ký (`POST /api/v1/data/models`, `purpose=SIMULATION`, `artifactPath` = thư mục đó) → đổi
   trạng thái `DEPLOYED`. simulation-service gọi `POST /v1/models/reload`, engine nạp model.
3. `GET /api/v1/simulation/availability` → `available=true` khi engine trả lời `GET /health` (cache `app.ai-engine.health-cache-ttl`,
   15 s) và id model nằm trong `loadedModels`.
4. Chạy kịch bản: phiên `QUEUED` → nền (pool `app.simulation.executor`) `RUNNING` → dựng baseline → `POST /v1/simulate` → ghi
   `simulation_results` → `COMPLETED` (hoặc `FAILED` + `errorCode` / `errorMessage`). Phiên treo quá `app.simulation.stale-after`
   → `FAILED` (`simulation.run.interrupted`).

Request `POST /v1/simulate` (hợp đồng 2.3):

```json
{"sessionId": "…", "modelVersionId": "…", "start": "2026-10-20T00:00:00Z", "hours": 24, "stepHours": 1,
 "regions": [{"regionCode": "01", "lat": 21.0, "lon": 105.8, "areaKm2": 3359.8,
              "baseline": [{"time": "…", "temp": 25.1, "humidity": 80, "precipitation": 0.2, "windSpeed": 2.6, "pressure": 1010.2, "cloudCover": 60}]}],
 "adjustments": {"global": {"temperature": 2.0, "humidity": -10, "precipitation": 30, "windSpeed": 0, "pressure": 0, "cloudCover": 0},
                 "areas": [{"regionCodes": ["01", "31"], "params": {"temperature": 1.0, "humidity": 0, "precipitation": 50, "windSpeed": 0, "pressure": 0, "cloudCover": 0}},
                           {"regionCodes": ["01", "31"], "params": {"temperature": 3.0}}]},
 "mode": "SHOCK"}
```

`regions[]` = **mọi tỉnh** (34) + các vùng của kịch bản: kết quả lưu cho mọi tỉnh để xem ảnh hưởng lan ra ngoài vùng kịch bản
(`GET /sessions/{id}/results`, `/results/{regionCode}`), đánh giá so với thực đo chỉ tính các tỉnh của kịch bản
(`session.regionCodes`). `global` luôn đủ 6 khóa = `defaultValue` (tỉnh ngoài kịch bản không bị điều chỉnh); area đầu tiên =
tham số chung của kịch bản cho các tỉnh của kịch bản (đủ 6 khóa), các area sau = vùng tự vẽ (ghi đè theo từng khóa, area sau
thắng); `areas[].regionCodes` luôn nằm trong `regions[]`. `mode` = cách áp điều chỉnh của kịch bản (`SHOCK` mặc định |
`SUSTAINED`, trường `mode` của `POST/PUT /scenarios`, chép vào phiên; xem `ai-engine/README.md` mục 3). `lat` / `lon` = tâm tỉnh, `areaKm2` = diện tích tỉnh (`administrative_boundaries.areaKm2`; engine dùng làm bán kính vùng điều chỉnh). Phản hồi:
`{"modelVersionId", "results": [{"regionCode", "hours": [{"time", "temp", …}]}]}` (thời gian ISO-8601 có `Z` hoặc offset; trường
lạ bị bỏ qua). Lỗi engine: 503 `model.unavailable` → phiên FAILED `simulation.engine.unavailable`; 400/422/500 → FAILED
`simulation.run.engineError` kèm chi tiết.

## 6. Cấu hình (`app.*`, mặc định trong `config/AppProperties.java`)

| Khóa | Mặc định | Ý nghĩa |
|---|---|---|
| `app.simulation.params` | 6 tham số (xem `application.yml`) | Khóa, đơn vị, DELTA/PERCENT, khoảng, bước, mặc định |
| `app.simulation.event-strength.min` / `max` | 0 / 1.5 | Độ mạnh khối khí cho phép khi mô phỏng đợt thời tiết có thật |
| `app.simulation.limits.*` | 72 giờ, 7 ngày lùi, 7 ngày tới, 34 tỉnh | Giới hạn kịch bản |
| `app.simulation.default-hours` | 24 | Số giờ mặc định của `/baseline` |
| `app.simulation.max-custom-areas` | 10 | Số vùng tự vẽ tối đa |
| `app.simulation.executor.*` | 2 / 4 / hàng đợi 20 | Thread pool chạy mô phỏng |
| `app.simulation.stale-after`, `stale-check-cron` | 30m, mỗi 5 phút | Phiên treo → FAILED |
| `app.simulation.baseline.*` | EXTERNAL_API / OPEN_METEO / 72 | Nguồn baseline |
| `app.simulation.region-cache-ttl` | 10m | Cache danh mục tỉnh |
| `app.ai-engine.base-url` | `${AI_ENGINE_URL:http://localhost:8090}` | ai-engine |
| `app.ai-engine.api-key` | `${AI_ENGINE_API_KEY:}` | Header `X-Api-Key` (rỗng = không gửi) |
| `app.ai-engine.connect-timeout` / `read-timeout` / `health-timeout` | 2s / 120s / 2s | Timeout |
| `app.ai-engine.health-cache-ttl` | 15s | Cache `GET /health` |
| `app.ai-engine.retries` / `retry-backoff` | 1 / 1s | Thử lại khi lỗi kết nối |
| `app.data.observation-max-range-days` | 31 | Khoảng tra cứu quan trắc tối đa |
| `app.exports.dir` | `${EXPORTS_DIR:${user.home}/weathertwin/exports}` | Thư mục file xuất |
| `app.exports.retention` / `cleanup-cron` | 7d / mỗi giờ | Hạn giữ file |
| `app.exports.max-rows` / `max-range-days` / `default-range` | 200000 / 366 / 7d | Giới hạn xuất |
| `app.exports.executor.*` | 1 / 2 / hàng đợi 20 | Thread pool sinh file |
| `app.jobs.owners`, `base-path`, timeout | xem `application.yml` | Đồng bộ ngay qua service1 / service2 |
| `app.paging.default-size` / `max-size` | 20 / 100 | Phân trang |

Khóa có ở cả `simulation-service/src/main/resources/application.yml` và
`config-service/src/main/resources/config/simulation-service/application.yml` phải cùng giá trị.

## 7. Dữ liệu (weather_db)

- Đọc / ghi: `simulation_scenarios`, `simulation_sessions`, `simulation_results`, `simulation_evaluations`, `export_jobs`,
  `ai_model_versions`, `weather_data_sources` (chỉ `$set` trường quản trị), `meteorological_zones` (seed khi rỗng).
- Chỉ đọc: `administrative_boundaries`, `hourly_forecasts`, `forecast_archive`, `observed_weather_history`,
  `raw_weather_ingestions`.
- Index: `config/MongoIndexInitializer` (cùng tên với `database/mongodb/02_init_weather_db.js`, `auto-index-creation: false`).
- Vùng khí hậu: `seed/climate-zones.json` (B1 Tây Bắc, B2 Đông Bắc, B3 Đồng bằng Bắc Bộ, B4 Bắc Trung Bộ, N1 Nam Trung Bộ,
  N2 Tây Nguyên, N3 Nam Bộ; 34 tỉnh, mỗi tỉnh một vùng theo tỉnh lỵ), giống mục vùng khí hậu của `03_seed_weather_db.js`.

## 8. Kiểm thử

```bash
mvn -q -B clean test -pl simulation-service
```

Test tích hợp dùng MongoDB cục bộ, DB tạm `wf_test_sim_<random>` (drop khi xong), ai-engine giả (`support/AiEngineStub`) và
service1 / service2 giả (`support/JobServiceStub`, qua SimpleDiscoveryClient). Kiểm tra document khớp validator thật: khởi tạo DB
bằng `WF_DB=wf_test_sim_validators mongosh --file database/mongodb/02_init_weather_db.js` rồi chạy test với
`-Dsim.test.db=wf_test_sim_validators`.
