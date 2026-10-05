# WeatherTwin AI – Backend

Microservice Spring Boot 3.2 / Spring Cloud 2023 (Java 17, chạy trên JDK 17+, đã chạy thử trên JDK 22; Maven multi-module)
cho hệ thống Bản sao số thời tiết Việt Nam.
Lưu trữ MongoDB, cache phân tán Hazelcast, xác thực JWT qua api-gateway.

## Module

| Module | Cổng | Vai trò |
|---|---|---|
| `service-registry` | 8761 | Eureka – đăng ký / tìm service |
| `config-service` | 8888 | Spring Cloud Config (native): cấu hình tập trung tại `src/main/resources/config/<service>/application.yml` |
| `api-gateway` | 8080 | Cổng vào duy nhất `/api/v1/**`, kiểm tra JWT, CORS |
| `authen-service` | 8084 | Đăng ký / đăng nhập (mật khẩu, OTP SMS, SSO Google/Microsoft), refresh token |
| `service1` | 8081 | Bản đồ & địa lý: ranh giới 34 tỉnh / 3.321 xã, tìm kiếm địa điểm, vị trí của tôi, lớp thời tiết, cảnh báo 48 giờ tới, địa điểm yêu thích |
| `service2` | 8082 | (chưa triển khai) – hướng dẫn cho người làm: [`service2/README.md`](service2/README.md) |
| `hazelcast-service` | 8083 / 5701 | Thành viên Hazelcast + API quản trị cache |
| `commons` | – | Dùng chung: `dto/ApiResponse`, `exception/` (`AppException`, `GlobalExceptionHandler`), đa ngôn ngữ (`config/I18nConfig`, `config/I18nProperties`, `i18n/Messages`) |
| `security-common` | – | JWT dùng chung: `jwt/` (`JwtTokenProvider`, `JwtAuthenticationFilter`), `config/` (`JwtProperties`, `JwtSecurityAutoConfiguration`) |
| `database/` | – | Script khởi tạo MongoDB (collection, validator, index, seed) – xem `database/README.md` |

## Cấu trúc trong một service

Mọi service (`authen-service`, `hazelcast-service`, `service1`, ...) dùng chung một cấu trúc **phân lớp** (layered).
Chỉ tạo package khi có class thuộc lớp đó (không để package rỗng):

```
<service>/src/main/java/com/weather/<service>/
├── controller/      REST controller: nhận + validate input, gọi service (interface), bọc ApiResponse; không chứa nghiệp vụ
├── service/         CHỈ interface (vd. BoundaryService), Javadoc mô tả từng nghiệp vụ đặt trên method của interface
│   └── impl/        cài đặt XxxServiceImpl implements XxxService (@Service) – nơi xử lý nghiệp vụ chính
├── dto/
│   ├── request/     body request (record + Bean Validation, message là khóa i18n)
│   └── response/    payload trả về qua controller
├── repository/      truy cập dữ liệu: interface Spring Data XxxRepository; truy vấn đặc thù (bulk, geo, upsert từng trường,
│   │                findAndModify) ở fragment XxxRepositoryCustom + XxxRepositoryCustomImpl; kho dữ liệu đóng gói sẵn
│   └── support/     helper dùng chung cho các CustomImpl (vd. chạy bulk + gom kết quả)
├── model/           dữ liệu lưu trữ: mỗi collection MongoDB một class @Document, kiểu nhúng (sub-document); kiểu giá trị
│                    dùng chung giữa các lớp, không phải @Document (vd. WeatherSnapshotEntry, SocialProfile)
├── mapper/          XxxMapper (@Component, thuần): MỌI chuyển đổi model -> dto/response và dto/request -> model
├── client/          XxxClient: MỌI lời gọi HTTP ra API bên ngoài (circuit breaker / rate limiter, kiểu kết quả của nguồn)
├── scheduler/       job định kỳ (@Scheduled), khóa job
├── component/       bean hỗ trợ dùng chung giữa các service (danh mục, chỉ mục, xử lý style...)
├── cache/           truy cập cache (Hazelcast / bộ nhớ)
├── util/            hàm tĩnh tiện ích (không phải bean)
├── constant/        tên dùng chung: collection MongoDB, map Hazelcast... (final class, constructor private)
├── exception/       kiểu exception riêng của service, @RestControllerAdvice riêng nếu cần (lỗi chung dùng GlobalExceptionHandler của commons)
└── config/          cấu hình Spring (@Configuration, bean RestClient / Hazelcast / Mongo), *Properties (@ConfigurationProperties app.*)
```

### Quy ước đặt tên

| Package | Hậu tố / dạng | Ví dụ |
|---|---|---|
| `controller/` | `*Controller` | `BoundaryController` |
| `service/` | interface `*Service` | `SearchService` |
| `service/impl/` | `*Impl` (`XxxServiceImpl implements XxxService`) | `SearchServiceImpl`, `TwilioSmsSenderImpl` |
| `repository/` | `*Repository` (interface `extends MongoRepository<Model, Id>`), fragment `*RepositoryCustom` + `*RepositoryCustomImpl` | `UserRepository`, `AdministrativeBoundaryRepositoryCustomImpl`, `GeoResourceRepository` |
| `repository/support/` | helper dùng chung cho các CustomImpl | `BulkWriteSupport`, `BulkResult` |
| `model/` | tên số ít theo collection, PascalCase, không hậu tố | `User`, `AdministrativeBoundary`, `WeatherGridData` |
| `mapper/` | `*Mapper` (`@Component`, không inject repository, không I/O) | `UserMapper`, `AdministrativeBoundaryMapper` |
| `client/` | `*Client` (mỗi API bên ngoài một client) | `OpenMeteoClient`, `BasemapStyleClient`, `TwilioClient` |
| `dto/request/` | `*Request` | `MyLocationRequest` |
| `dto/response/` | `*Response` (mọi kiểu top-level) | `MapConfigResponse`, `UnitDetailResponse` |
| `util/` | `*Utils` (final class, constructor private, chỉ method tĩnh) | `TextUtils`, `PhoneUtils` |
| `constant/` | `*Constants` hoặc tên mô tả nhóm hằng | `MongoCollections`, `CacheNames` |
| `config/` | `*Config` (@Configuration), `*Properties` (@ConfigurationProperties) | `ResilienceConfig`, `HttpClientConfig`, `AppProperties` |
| `exception/` | `*Exception`, `*ExceptionHandler` (@RestControllerAdvice) | `OpenMeteoException`, `GlobalExceptionHandler` (commons) |

- Kiểu con chỉ dùng trong một response là **record lồng** trong response đó (vd. `MapConfigResponse.Basemap`,
  `ReverseGeocodeResponse.ProvinceRef`, `SearchResponse.Item`); kiểu dùng chung cho nhiều response để top-level và cũng có
  hậu tố `Response` (vd. `LayerConfigResponse`). Tên field JSON do tên component của record quyết định, không phụ thuộc tên kiểu.
- **Mapper**: mọi chuyển đổi model -> response DTO (và request DTO -> model) nằm trong `mapper/`. Mapper là bean `@Component`
  **thuần**: chỉ nhận dữ liệu qua tham số, không inject repository, không gọi I/O (dữ liệu cần thêm do service / component
  nạp trước rồi truyền vào, vd. `UserProfileServiceImpl` nạp nhà cung cấp SSO rồi gọi `UserMapper`). Service impl, component,
  seeder gọi mapper, không tự `new XxxResponse(...)` từ model. Response chỉ dựng từ cấu hình / giá trị lúc chạy (không từ
  model, vd. `MapConfigResponse`) được dựng ngay trong Impl.
- **Client**: mọi lời gọi HTTP ra API bên ngoài (Open-Meteo, Photon, Nominatim, OpenFreeMap, Twilio...) nằm trong `client/`
  (`*Client`); bean `RestClient` (timeout, User-Agent) khai báo ở `config/HttpClientConfig`. Service không gọi HTTP trực tiếp.
- Không hardcode: tên collection MongoDB, tên map Hazelcast, tên header, đường dẫn API, múi giờ chỉ khai báo **một** hằng số
  (`constant/`); tham số tinh chỉnh (URL nguồn ngoài, timeout, TTL, rate limit, giới hạn, ngưỡng circuit breaker, Cache-Control
  max-age) đặt trong `*Properties` (`app.*`, kebab-case) với giá trị mặc định bằng giá trị đang dùng;
  `@Scheduled(zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")`. Các prefix có sẵn sau được giữ nguyên vì đã gắn với
  cấu hình / biến môi trường: `jwt.*` (`JwtProperties`), `gateway.security.*` (`GatewaySecurityProperties`),
  `weather.hazelcast.*` (`HazelcastMemberProperties`).

Quy tắc: controller và các bean khác chỉ phụ thuộc vào **interface** service (không inject `...Impl`); kiểu dữ liệu
trả qua API nằm trong `dto/response/`, không lồng trong class Impl. Package đặc thù của từng service (vd. `security/`
ở authen-service, `seeder/` seed dữ liệu khi khởi động ở service1) được giữ ở cùng cấp.

### Truy cập MongoDB

- Mỗi collection có **một** class `@Document` trong `model/` và **một** `XxxRepository` trong `repository/`.
- `MongoTemplate`, `org.bson.*`, `com.mongodb.*`, `Criteria` / `Query` / `Update` / `BulkOperations` / `Aggregation` chỉ được
  dùng trong `repository/` (các `*RepositoryCustomImpl`, `support/`) và `config/` (khởi tạo collection / index). Service, component,
  scheduler, seeder, controller chỉ làm việc với model, dto và interface repository.
- Truy vấn đơn giản dùng derived query / `@Query` / `@Aggregation` trên interface; truy vấn đặc thù (bulk, geo, upsert từng trường,
  findAndModify) đặt ở fragment `XxxRepositoryCustom` + `XxxRepositoryCustomImpl` (Spring Data tự nhận theo tên, Impl không gắn
  `@Component`, nhận `MongoTemplate` qua constructor).
- Không cần cả document thì luôn **projection** (`fields` của `@Query`, interface projection, `include`/`exclude` trong CustomImpl).
  `@Query` trả một kết quả chỉ dùng cho tra cứu theo `_id`; điều kiện khác có thể khớp nhiều document thì dùng `findOne` / limit 1
  trong CustomImpl.
- Ghi: `insert` khi cần phát hiện trùng (unique index -> `DuplicateKeyException`); cập nhật / upsert từng trường bằng
  `$set` / `$setOnInsert` / `$inc` trong custom repository. **Không** dùng `save()` / `saveAll()` thay cho hai cách trên
  (ghi đè cả document, mất thay đổi đồng thời).
- Mỗi lượt ghi hàng loạt là **một** `bulkOps` (một round trip), không ghi từng document trong vòng lặp.
- `spring.data.mongodb.auto-index-creation=false`: model không khai báo `@Indexed` / `@CompoundIndex` / `@TimeSeries`;
  `config/MongoIndexInitializer` là nơi duy nhất tạo collection / index (tên index trùng với script `database/mongodb`).
- service1 **không ghi `_class`** (`config/MongoConfig`) vì `weather_db` là DB dùng chung theo hợp đồng, document phải giữ đúng
  hình dạng; authen-service giữ mặc định của Spring.
- Kiểu kết quả truy vấn không phải document (projection, dòng aggregation) lồng trong repository trả về nó
  (vd. `WeatherGridDataRepository.LatestPerGrid`). Mapper không nhận kiểu này: service tách các field rồi truyền vào
  (vd. `WeatherGridDataMapper.toSnapshotEntry(observedAt, metrics)`).

Ví dụ `service1` (bản đồ / địa lý / thời tiết):

```
service1/src/main/java/com/weather/service1/
├── controller/      MapController, BoundaryController, GeoController, WeatherMapController, AdvisoryController,
│                    FavoriteController
├── service/         LayerConfigService, MapConfigService, StyleService, BoundaryService, LocationContextService,
│   │                ReverseGeocodeService, SearchService, GridService, WeatherIngestionService, WeatherQueryService,
│   │                WeatherSnapshotService, AdvisoryService (cảnh báo 48 giờ tới, mưa giờ đi làm), FavoriteService
│   └── impl/        *ServiceImpl tương ứng
├── dto/request/     MyLocationRequest, FavoritesRequest, CommuteWindowsRequest
├── dto/response/    MapConfigResponse, LayerConfigResponse, UnitDetailResponse, ReverseGeocodeResponse, SearchResponse,
│                    LayerValuesResponse, AllValuesResponse, GridValuesResponse (bản đồ nhiệt: giá trị theo điểm lưới),
│                    AdvisoryListResponse, RegionAdvisoryResponse, AdvisoryItemResponse (dùng chung), FavoritesResponse
├── model/           AdministrativeBoundary, Landmark, GridPoint, WeatherGridData, RegionWeatherCurrent, RawWeatherIngestion,
│                    WeatherDataSource, WeatherLayerConfig, UserLocationContext, JobLock, HourlyForecast, UserPreference,
│                    WeatherMetrics (METRICS nhúng), ForecastMetrics (metrics của hourly_forecasts), CommuteWindow (khung giờ
│                    đi làm, nhúng trong user_preferences), GeoJsonResource (GeoJSON nén sẵn trong classpath),
│                    WeatherSnapshot / WeatherSnapshotEntry (ảnh chụp thời tiết lưu JSON trên Hazelcast, không phải @Document),
│                    Advisory / AdvisorySnapshot / CommuteOutlook + enum AdvisoryType, AdvisoryLevel, CommuteVerdict (kết quả
│                    đánh giá cảnh báo, không phải @Document)
├── repository/      XxxRepository cho từng collection (+ XxxRepositoryCustom / XxxRepositoryCustomImpl khi cần truy vấn
│   │                đặc thù, vd. HourlyForecastRepositoryCustom: upsert hàng loạt / lượt phát hành mới nhất / dọn lượt cũ,
│   │                UserPreferenceRepositoryCustom: $set từng trường), GeoResourceRepository (GeoJSON ranh giới nén sẵn)
│   └── support/     BulkWriteSupport, BulkResult
├── mapper/          AdministrativeBoundaryMapper, LandmarkMapper, ExternalPlaceMapper, UserLocationContextMapper,
│                    RegionWeatherMapper, WeatherGridDataMapper, WeatherSnapshotMapper, WeatherLayerConfigMapper,
│                    HourlyForecastMapper, AdvisoryMapper, UserPreferenceMapper
├── client/          OpenMeteoClient, PhotonClient, NominatimClient, BasemapStyleClient (+ ExternalPlace, GuardedCall)
├── scheduler/       WeatherScheduler (tỉnh 15 phút, lưới 60 phút, dự báo theo giờ lúc phút thứ 10), JobLockManager
├── seeder/          GeoSeeder (ranh giới, địa danh, cấu hình lớp, nguồn dữ liệu; gọi MongoIndexInitializer trước)
├── component/       StylePatcher, SpecialZones, ForeignCoast (bờ biển nước láng giềng cho reverse điểm trên biển), UnitCatalog,
│                    AdminLookup, LocalSearchIndex, DefaultLayerCatalog (4 lớp mặc định), AdvisoryRules (luật cảnh báo thuần)
├── cache/           GeoCache
├── util/            GeoJsonUtils, GeoMathUtils, SovereigntyUtils, TextUtils, TimeUtils, CommuteWindowUtils
├── constant/        MongoCollections (tên collection), CacheNames (tên IMap Hazelcast), GeoResources (dữ liệu địa lý đóng gói),
│                    ApiPaths (đường dẫn API), MapThemes, WeatherLayers, WeatherSources, WeatherJobs, SearchCodes
├── exception/       OpenMeteoException
└── config/          AppProperties, AsyncConfig, HttpClientConfig, HazelcastClientConfig, ResilienceConfig, TomcatConfig,
                     MongoConfig, MongoIndexInitializer
src/main/resources/
├── application.yml          cấu hình mặc định khi chạy không có config-service
├── hazelcast-client.yaml    Hazelcast client (tên cụm / member ghi đè từ app.cache.cluster.*, xem HazelcastClientConfig)
├── i18n/messages*.properties message theo ngôn ngữ
├── basemap/                 style dự phòng khi OpenFreeMap lỗi
└── geo/                     dữ liệu ranh giới / địa danh đóng gói sẵn; foreign-coast.geojson: dải đất ven biển Campuchia,
                             Thái Lan, Trung Quốc đại lục + Hải Nam (Natural Earth 1:10m, public domain; không chứa đảo nào
                             khác, nguồn / cách xử lý ở "metadata" của file)
```

### service1: cảnh báo 48 giờ tới & địa điểm yêu thích

Job `WeatherScheduler.forecastJob` (`app.advisory.forecast-cron`, mặc định phút thứ 10 mỗi giờ; khóa `job_locks` theo
`app.advisory.forecast-slot`; chạy một lượt khi khởi động nếu lượt mới nhất cũ hơn một lượt; bật / tắt cùng
`app.weather.scheduler-enabled` / `startup-fetch`) gọi Open-Meteo **một** request gộp 34 tâm tỉnh (10 biến hourly,
`past_hours` = các giờ đã qua của hôm nay, `forecast_hours` = `app.advisory.horizon-hours`), upsert `hourly_forecasts`
(`issuedAt` = mốc bắt đầu lượt), mỗi tỉnh chỉ giữ `app.advisory.keep-issuances` lượt, ghi `raw_weather_ingestions` và
`weather_data_sources.OPEN_METEO` như các job khác. `component/AdvisoryRules` đánh giá lượt mới nhất của từng tỉnh (ngưỡng theo
QĐ 18/2021/QĐ-TTg và thang Beaufort; `type` / `level` / `verdict` là mã cố định, `title` / `message` dịch theo `Accept-Language`):

| Loại (`type`) | Mức | Điều kiện mặc định |
|---|---|---|
| `HEAT` / `HEAT_SEVERE` / `HEAT_EXTREME` | WARNING / WARNING / DANGER | Nhiệt độ cao nhất ngày ≥ 35 / 37 / 39 °C (các ngày liên tiếp gộp một đợt) |
| `COLD` / `COLD_SEVERE` | WARNING / DANGER | Nhiệt độ trung bình ngày (ngày đủ 24 giờ) ≤ 15 °C (rét đậm) / ≤ 13 °C (rét hại) |
| `HEAVY_RAIN` | WARNING / DANGER | Tổng lượng mưa trong 24 giờ trượt ≥ 50 / ≥ 100 mm |
| `STRONG_WIND` | WARNING / DANGER | Gió ≥ 39 km/h (cấp 6) hoặc giật ≥ 50 km/h trong ≥ 1 giờ / gió ≥ 62 km/h (cấp 8) |
| `HUMID` (nồm ẩm) | INFO | Độ ẩm ≥ 90 % và nhiệt độ − điểm sương ≤ 1,5 °C trong ≥ 3 giờ liên tiếp |
| `FOG` (sương mù) | INFO | Tầm nhìn < 1000 m trong ≥ 1 giờ |

Mưa giờ đi làm: với mỗi khung giờ (mặc định `07:00-09:00`, `17:00-19:00`; người dùng lưu riêng; tham số `commute` ghi đè) của hôm
nay (khung đã kết thúc bị bỏ) và ngày mai: xác suất mưa lớn nhất, tổng lượng mưa và `verdict` = `DRY` (xác suất < 30 % và mưa
< 0,2 mm), `MAYBE` (xác suất < 60 %) hoặc `RAIN`.

| Endpoint | Ghi chú |
|---|---|
| `GET /api/v1/map/advisories` | `{ issuedAt, horizonHours, items: [{ regionCode, regionName, type, level, from, to, peakValue, unit, title }] }`: cảnh báo đang hiệu lực của 34 tỉnh, sắp theo `level` giảm dần rồi `from`; cache Hazelcast `advisories` (`app.advisory.cache-ttl`), job nạp xong làm mới ngay |
| `GET /api/v1/map/advisories/{regionCode}?commute=07:00-09:00,17:00-19:00` | `{ regionCode, regionName, issuedAt, items, commute: [{ day (TODAY / TOMORROW), date, start, end, maxPrecipitationProbability, precipitationSum, verdict, message }] }`; tỉnh lạ → 404 `boundary.province.notFound`, `commute` sai → 400 `advisory.commute.invalid`; không có `commute` thì dùng khung đã lưu của X-User-Id (nếu có), không có nữa thì khung mặc định |
| `GET /api/v1/geo/favorites` | Cần đăng nhập: X-User-Id do gateway gắn, thiếu → 401 `error.unauthorized`. `{ regions: [{ regionCode, regionName, weather: { temp, weatherCode, isDay, precipitationProbability }, advisories: [{ type, level, title }] }], commuteWindows: [{ start, end }] }` |
| `PUT /api/v1/geo/favorites` | Body `{ regionCodes: [...] }` (thay toàn bộ, bỏ mã trùng): mã tỉnh lạ → 400 `geo.favorites.region.invalid`, quá `app.geo.max-favorites` → 400 `geo.favorites.tooMany`; trả như GET |
| `PUT /api/v1/geo/favorites/commute` | Body `{ windows: [{ start: "07:00", end: "09:00" }] }` (1 tới `app.advisory.commute.max-windows` khung, start < end, sai → 400 `advisory.commute.invalid`); trả như GET |

Dữ liệu người dùng nằm ở `user_preferences` (`_id` = userId dạng chuỗi): service1 chỉ `$set` `watchedRegionCodes`,
`commuteWindows`, `updatedAt`. Tham số (`AppProperties.AdvisoryProps`, mặc định trong ngoặc): `app.advisory.forecast-cron`
(`0 10 * * * *`), `forecast-slot` (60m), `horizon-hours` (48), `keep-issuances` (2), `cache-ttl` (5m),
`heat.warning` / `severe` / `extreme` (35 / 37 / 39), `cold.warning` / `severe` / `min-hours` (15 / 13 / 24),
`heavy-rain.warning` / `danger` / `window-hours` / `wet-hour-min` (50 / 100 / 24 / 0.1),
`strong-wind.speed` / `gust` / `danger-speed` / `min-hours` (39 / 50 / 62 / 1), `humid.humidity` / `dew-point-spread` /
`min-hours` (90 / 1.5 / 3), `fog.visibility` / `min-hours` (1000 / 1), `commute.windows` (`07:00-09:00`, `17:00-19:00`),
`commute.max-windows` (3), `commute.dry-probability` / `dry-precipitation` / `rain-probability` (30 / 0.2 / 60);
`app.geo.max-favorites` (10).

Các service khác (cùng quy ước, chỉ có package cần dùng):

```
authen-service/    controller/ AuthController · service/ AuthService, TokenService, OtpService, SocialLoginService,
                   UserProfileService, SmsSender (+ impl/) · mapper/ UserMapper, SocialAccountMapper · client/ TwilioClient ·
                   security/ OAuth2 success/failure handler, RestAuthenticationEntryPoint · model/, repository/, dto/ ·
                   util/ HashUtils, PhoneUtils, MongoErrorUtils · config/ AppProperties, SecurityConfig, HttpClientConfig,
                   MongoIndexInitializer
api-gateway/       security/ JwtAuthGlobalFilter · component/ GatewayMessages (message i18n theo Accept-Language) ·
                   config/ GatewayI18nConfig, GatewayI18nProperties, GatewaySecurityProperties
hazelcast-service/ controller/ CacheController · service/ CacheAdminService (+ impl/) · dto/response/ ·
                   security/ AdminGuard · config/ HazelcastMemberConfig, HazelcastMemberProperties
```

## Đa ngôn ngữ (i18n)

- Không viết message trực tiếp trong code. Message nằm trong `i18n/messages.properties` (tiếng Việt, mặc định) và
  `i18n/messages_en.properties` của từng service; message chung ở `commons/src/main/resources/i18n/common*.properties`.
- Ngôn ngữ lấy từ header `Accept-Language` (hỗ trợ `vi`, `en`; khác thì dùng `vi`).
- Ném lỗi bằng khóa: `throw AppException.conflict("auth.email.exists")`; validation: `@NotBlank(message = "{auth.email.required}")`.
- Response luôn có `code` cố định (để client xử lý) và `message` đã dịch:
  `{ "success": false, "code": "auth.credentials.invalid", "message": "Incorrect account or password" }`.
- Thêm ngôn ngữ: tạo `messages_<mã>.properties` (và `common_<mã>.properties`), khai báo `app.i18n.supported-locales`.

## Cấu hình & biến môi trường

- Cấu hình chạy thật nằm ở `config-service/src/main/resources/config/<service>/application.yml` (config-service phát, ghi đè
  `src/main/resources/application.yml` của từng service). Khóa có ở cả hai bản phải cùng giá trị / cùng biến môi trường.
  Khi đổi cấu hình trong config-service cần build lại và khởi động lại config-service.
- Địa chỉ hạ tầng, secret, khóa API và công tắc tính năng đọc từ biến môi trường có giá trị mặc định cho dev; danh sách
  đầy đủ kèm giải thích ở `.env.example` (copy thành `.env`, file này đã nằm trong `.gitignore`).
  Ở môi trường thật bắt buộc đặt `JWT_SECRET` và client secret SSO.
- Spring Boot **không tự đọc** `.env`: nạp vào shell trước khi chạy `java -jar` (Git Bash / Linux: `set -a; . ./.env; set +a`)
  hoặc khai báo trong Run Configuration / EnvFile của IDE. Không nạp thì service chạy bằng giá trị mặc định dev
  (kể cả `JWT_SECRET` mẫu công khai).
- Biến đặt nhưng để **trống** (`JWT_SECRET=`) không lấy giá trị mặc định mà ghi đè bằng chuỗi rỗng: chỉ đặt khi có giá trị thật.
- Không dùng `SERVER_PORT` chung: Spring Boot áp biến này cho mọi service. Đổi cổng một service: `--server.port=<cổng>`.
- Tham số tinh chỉnh khác (`app.*`) và giá trị mặc định nằm trong `config/*Properties` của từng service; đổi khi chạy bằng
  `--app.weather.timeout=20s` hoặc biến môi trường theo quy tắc của Spring (`APP_WEATHER_TIMEOUT=20s`).

| Biến | Dùng ở | Ý nghĩa |
|---|---|---|
| `CONFIG_SERVER_URL`, `EUREKA_URL` | api-gateway, authen-service, hazelcast-service, service1 | Config server, Eureka |
| `AUTH_MONGODB_URI`, `WEATHER_MONGODB_URI` | authen-service, service1 | MongoDB `weather_auth_db`, `weather_db` |
| `FRONTEND_URL` | authen-service | URL cụ thể của FE để redirect sau SSO |
| `CORS_ALLOWED_ORIGIN_PATTERNS` | api-gateway | Origin được gọi API (mẫu, hỗ trợ cổng `[*]`) |
| `JWT_SECRET` | authen-service, api-gateway | Khóa ký JWT (tối thiểu 32 byte), giống nhau ở authen-service (ký) và api-gateway (kiểm tra); hazelcast-service không đọc JWT mà tin header `X-User-Roles` do gateway gắn |
| `GOOGLE_*`, `MICROSOFT_*` | authen-service | Client SSO |
| `SMS_PROVIDER`, `TWILIO_*` | authen-service | Gửi OTP (`console` / `twilio`) |
| `HZ_CLUSTER_NAME`, `HZ_MEMBERS`, `HZ_PORT` | hazelcast-service (member), service1 (client) | Cụm Hazelcast |
| `HZ_INSTANCE_NAME`, `HZ_PUBLIC_ADDRESS` | hazelcast-service | Tên instance, địa chỉ quảng bá cho client |
| `HAZELCAST_ENABLED`, `PHOTON_ENABLED`, `NOMINATIM_ENABLED`, `WEATHER_SCHEDULER_ENABLED`, `NOMINATIM_USER_AGENT` | service1 | Bật / tắt cache cụm, nguồn geocode, job thời tiết; User-Agent gọi nguồn ngoài |

## Chạy

Yêu cầu: JDK 17 trở lên (build nhắm Java 17, đã chạy thử trên JDK 22), MongoDB 8 tại `localhost:27017` (khởi tạo bằng
script trong `database/mongodb`).

```bash
mvn clean install            # build + chạy test toàn bộ module
```

Khởi động theo thứ tự (mỗi service chờ service trước sẵn sàng):
`service-registry` → `config-service` → `hazelcast-service` → `authen-service` → `service1` → `api-gateway`

```bash
java -jar service-registry/target/service-registry-1.0.0.jar
java -jar config-service/target/config-service-1.0.0.jar
# ... tương tự cho các service còn lại
```

Frontend gọi qua gateway: `http://localhost:8080/api/v1`.
