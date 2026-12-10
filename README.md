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
| `authen-service` | 8084 | Đăng ký / đăng nhập (mật khẩu, OTP SMS, SSO Google/Microsoft), refresh token, quản trị người dùng, nhật ký thao tác |
| `service1` | 8081 | Bản đồ & địa lý: ranh giới 34 tỉnh / 3.321 xã, tìm kiếm địa điểm, vị trí của tôi, 12 lớp thời tiết (hiện tại + 48 giờ dự báo), biển, bão, lũ sông, cảnh báo, chất lượng không khí, địa điểm yêu thích, thông báo, tùy chọn cá nhân – [`service1/README.md`](service1/README.md) |
| `service2` | 8082 | Dự báo theo vị trí (Module 2): theo giờ, 7–10 ngày, đối chiếu hôm qua, tìm kiếm / định vị, quan trắc (Open-Meteo Archive), lưu các bản dự báo đã phát hành (`forecast_archive`) cho huấn luyện AI – [`service2/README.md`](service2/README.md) |
| `simulation-service` | 8085 | Mô phỏng what-if (Module 3: kịch bản, phiên, kết quả theo giờ, so sánh với thực đo) và Dữ liệu & AI (Module 5: dữ liệu đầu vào, tra cứu, xuất Excel, phiên bản model AI, nguồn dữ liệu) – [`simulation-service/README.md`](simulation-service/README.md) |
| `chatbot-service` | 8086 | Trợ lý AI (Module 4): hỏi đáp thời tiết / cảnh báo / bão / lũ, đề xuất và giải thích mô phỏng, lịch sử trò chuyện giữ 7 ngày; dùng Ollama (Qwen2.5-3B) – [`chatbot-service/README.md`](chatbot-service/README.md) |
| `ai-engine` | 8090 | Python FastAPI: nạp model AI đã triển khai (`ai_model_versions`) và phục vụ `/v1/simulate` (chỉ mô phỏng, không dự báo bằng AI) – [`ai-engine/README.md`](ai-engine/README.md) |
| `ai-training` | – | Python: bài toán mô phỏng / dự báo, thuật toán, pipeline huấn luyện ERA5 (Colab / Kaggle), đánh giá, export và đăng ký model – [`ai-training/README.md`](ai-training/README.md) |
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
│                    AirQualityController, FavoriteController, MarineController, StormController, FloodController
├── service/         LayerConfigService, MapConfigService, StyleService, BoundaryService, LocationContextService,
│   │                ReverseGeocodeService, SearchService, GridService, WeatherIngestionService, WeatherQueryService,
│   │                WeatherSnapshotService, AdvisoryService (cảnh báo 48 giờ tới, mưa giờ đi làm), AirQualityService
│   │                (chất lượng không khí), FavoriteService, MarineService (biển), StormService (bão, GDACS),
│   │                FloodService (lũ sông, GloFAS)
│   └── impl/        *ServiceImpl tương ứng
├── dto/request/     MyLocationRequest, FavoritesRequest, CommuteWindowsRequest
├── dto/response/    MapConfigResponse, LayerConfigResponse, UnitDetailResponse, ReverseGeocodeResponse, SearchResponse,
│                    LayerValuesResponse, AllValuesResponse, GridValuesResponse (bản đồ nhiệt: giá trị theo điểm lưới),
│                    AdvisoryListResponse, RegionAdvisoryResponse, AdvisoryItemResponse (dùng chung), FavoritesResponse,
│                    AirQualityResponse, WeatherTimesResponse (thanh thời gian), MarineListResponse, MarinePointResponse,
│                    StormListResponse, StormResponse (dùng chung), FloodListResponse, FloodStationResponse,
│                    FloodThresholdsResponse (dùng chung)
├── model/           AdministrativeBoundary, Landmark, GridPoint, WeatherGridData, RegionWeatherCurrent, RawWeatherIngestion,
│                    WeatherDataSource, WeatherLayerConfig, UserLocationContext, JobLock, UserPreference, WeatherGridForecast
│                    (dự báo 48 giờ của lưới + điểm tỉnh), MarineForecast, TropicalCyclone, RiverStation, RiverDischarge,
│                    WeatherMetrics (METRICS nhúng), ForecastMetrics / ForecastPoint / ForecastSeries (dự báo theo giờ lấy từ
│                    service2 cho cảnh báo, không phải @Document), FloodOutlook, enum SeaState, StormCategory, FloodLevel,
│                    CommuteWindow (khung giờ
│                    đi làm, nhúng trong user_preferences), GeoJsonResource (GeoJSON nén sẵn trong classpath),
│                    WeatherSnapshot / WeatherSnapshotEntry (ảnh chụp thời tiết lưu JSON trên Hazelcast, không phải @Document),
│                    Advisory / AdvisorySnapshot / CommuteOutlook + enum AdvisoryType, AdvisoryLevel, CommuteVerdict (kết quả
│                    đánh giá cảnh báo, không phải @Document), AirQualitySeries / AirQualityPoint + enum AirQualityLevel
│                    (chất lượng không khí cache trên Hazelcast, không phải @Document)
├── repository/      XxxRepository cho từng collection (+ XxxRepositoryCustom / XxxRepositoryCustomImpl khi cần truy vấn
│   │                đặc thù, vd. WeatherGridForecastRepositoryCustom: upsert hàng loạt theo điểm + giờ,
│   │                UserPreferenceRepositoryCustom: $set từng trường; MarineForecastRepository: @Aggregation $filter các giờ),
│   │                GeoResourceRepository (GeoJSON ranh giới nén sẵn)
│   └── support/     BulkWriteSupport, BulkResult
├── mapper/          AdministrativeBoundaryMapper, LandmarkMapper, ExternalPlaceMapper, UserLocationContextMapper,
│                    RegionWeatherMapper, WeatherGridDataMapper, WeatherSnapshotMapper, WeatherLayerConfigMapper,
│                    AdvisoryMapper, UserPreferenceMapper, AirQualityMapper, ForecastPointMapper, WeatherGridForecastMapper,
│                    MarineMapper, StormMapper, FloodMapper
├── client/          OpenMeteoClient (current + hourly lưới), AirQualityClient (Open-Meteo Air Quality), MarineClient
│                    (Open-Meteo Marine), FloodClient (Open-Meteo Flood / GloFAS), GdacsClient (GDACS), ForecastServiceClient
│                    (service2), PhotonClient, NominatimClient, BasemapStyleClient (+ ExternalPlace, GuardedCall, OpenMeteoSupport)
├── scheduler/       WeatherScheduler (tỉnh 15 phút, dự báo lưới 3 giờ, cảnh báo mỗi giờ, biển 3 giờ, bão 30 phút, lũ hằng
│                    ngày, ngưỡng lũ 4 giờ), JobLockManager
├── seeder/          GeoSeeder (ranh giới, địa danh, cấu hình lớp, nguồn dữ liệu; gọi MongoIndexInitializer trước)
├── component/       StylePatcher, SpecialZones, ForeignCoast (bờ biển nước láng giềng cho reverse điểm trên biển), UnitCatalog,
│                    AdminLookup, LocalSearchIndex, DefaultLayerCatalog (12 lớp mặc định), AdvisoryRules (luật cảnh báo thuần),
│                    HazardScales (trạng thái biển, cấp bão, mức lũ), VietnamTerritory (khoảng cách tới đất liền / Hoàng Sa /
│                    Trường Sa, vùng Biển Đông), IngestionRecorder (raw_weather_ingestions + weather_data_sources)
├── cache/           GeoCache
├── util/            GeoJsonUtils, GeoMathUtils, SovereigntyUtils, TextUtils, TimeUtils, CommuteWindowUtils, MeteoUtils,
│                    StatsUtils (phân vị)
├── constant/        MongoCollections (tên collection), CacheNames (tên IMap Hazelcast), GeoResources (dữ liệu địa lý đóng gói),
│                    ApiPaths (đường dẫn API), MapThemes, WeatherLayers, WeatherSources, WeatherJobs, SearchCodes
├── exception/       OpenMeteoException, ForecastServiceException, GdacsException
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

Dữ liệu dự báo thuộc service2: `hourly_forecasts` / `daily_forecasts` chỉ do service2 ghi; service1 không ghi, không tạo index
cho hai collection này. Job `WeatherScheduler.advisoryJob` (`app.advisory.forecast-cron`, mặc định phút thứ 10 mỗi giờ; khóa
`job_locks` theo `app.advisory.forecast-slot`; bật / tắt cùng `app.weather.scheduler-enabled` / `startup-fetch`) gọi tuần tự 34
tỉnh `GET /api/v1/forecast/hourly?locationId=<mã tỉnh>&hours=<horizon-hours + 1>` của service2 qua Eureka
(`client/ForecastServiceClient`, RestClient `@LoadBalanced`, `app.advisory.forecast-service.*`: `base-url` (`http://service2`),
`connect-timeout` (2s), `timeout` (15s), `retries` (1), `retry-backoff` (2s), `request-delay` (300ms), `series-ttl` (6h)), đổi gió
m/s -> km/h, xác suất 0–1 -> %, tính điểm sương bằng công thức Magnus, ghép các giờ đã qua của hôm nay từ lượt trước, giữ chuỗi
từng tỉnh ở Hazelcast `advisories` (`series:<mã>`); tỉnh lỗi / service2 lỗi thì giữ chuỗi trước. `component/AdvisoryRules` đánh giá lượt mới nhất của từng tỉnh (mọi ngưỡng /
tên gọi trích nguồn ở `docs/tieu-chuan-khi-tuong.md`, không có nguồn thì không cảnh báo nên **không có** nồm ẩm, dông sét, sương
muối; `type` / `level` là mã cố định, `title` / `message` dịch theo `Accept-Language`):

| Loại (`type`) | Mức | Điều kiện mặc định |
|---|---|---|
| `HEAT` (nắng nóng) | WARNING | Nhiệt độ cao nhất ngày vượt quá 35 °C (QĐ 18/2021/QĐ-TTg Điều 5 khoản 21; các ngày liên tiếp gộp một đợt) |
| `COLD_SEVERE` (rét hại) | WARNING | Nhiệt độ trung bình ngày (ngày đủ 24 giờ) dưới 13 °C (khoản 18) |
| `HEAVY_RAIN` (mưa to / mưa rất to) | WARNING / DANGER | Tổng lượng mưa trong 24 giờ trượt trên 50 / trên 100 mm (khoản 17) |
| `STRONG_WIND` | WARNING / DANGER | Tốc độ gió (không tính gió giật) từ cấp 6 / cấp 8 Beaufort (bảng Met Office: km/h ÷ 1,852, làm tròn hải lý/giờ, cấp 6 từ 22, cấp 8 từ 34) trong ≥ 1 giờ; `peakValue` = tốc độ gió lớn nhất. Không phải cảnh báo chính thức trên đất liền |
| `FOG` (sương mù) | INFO | Tầm nhìn < 1000 m trong ≥ 1 giờ (WMO International Cloud Atlas) |
| `ROUGH_SEA` (sóng lớn, tỉnh ven biển) | WARNING / DANGER | Sóng tại điểm ngoài khơi (COAST) của tỉnh từ 2 m ("sóng lớn", QĐ 18/2021/QĐ-TTg Điều 5 khoản 13) / trên 4 m (mã WMO 3700 từ 6 trở lên) trong 48 giờ tới; `peakValue` = sóng lớn nhất (m) |
| `STORM` (bão / áp thấp nhiệt đới) | WARNING / DANGER | Bão GDACS còn hoạt động có vị trí hiện tại / dự báo trong 72 giờ cách đất liền, Hoàng Sa, Trường Sa ≤ 500 km hoặc đi vào Biển Đông; DANGER khi dự báo trong 48 giờ cách ≤ 200 km. Áp cho tỉnh ven biển (và tỉnh quản lý Hoàng Sa / Trường Sa) cách đường đi ≤ 300 km; `peakValue` = gió lớn nhất (km/h) |
| `FLOOD` (lũ sông) | WARNING / DANGER | Lưu lượng của trạm sông trong tỉnh đạt `HIGH` (≥ P90) / `VERY_HIGH` (≥ P98) trong 7 ngày tới; mức **tương đối** theo khí hậu 3 năm của trạm, không phải báo động BĐ1-BĐ3; `peakValue` = lưu lượng (m³/s) |

Mưa giờ đi làm: với mỗi khung giờ (mặc định `07:00-09:00`, `17:00-19:00`; người dùng lưu riêng; tham số `commute` ghi đè) của hôm
nay (khung đã kết thúc bị bỏ) và ngày mai: xác suất mưa lớn nhất và tổng lượng mưa (không kết luận "khô ráo / có thể mưa": không
có tiêu chuẩn).

| Endpoint | Ghi chú |
|---|---|
| `GET /api/v1/map/advisories` | `{ issuedAt, horizonHours, items: [{ regionCode, regionName, type, level, from, to, peakValue, unit, title }] }`: cảnh báo đang hiệu lực của 34 tỉnh, sắp theo `level` giảm dần rồi `from`; cache Hazelcast `advisories` (`app.advisory.cache-ttl`), job nạp xong làm mới ngay |
| `GET /api/v1/map/advisories/{regionCode}?commute=07:00-09:00,17:00-19:00` | `{ regionCode, regionName, issuedAt, items, commute: [{ day (TODAY / TOMORROW), date, start, end, maxPrecipitationProbability, precipitationSum, message }] }`; tỉnh lạ → 404 `boundary.province.notFound`, `commute` sai → 400 `advisory.commute.invalid`; không có `commute` thì dùng khung đã lưu của người dùng đang đăng nhập (JWT, nếu có), không có nữa thì khung mặc định |
| `GET /api/v1/geo/favorites` | Cần đăng nhập (access token), thiếu → 401 `error.unauthorized`. `{ regions: [{ regionCode, regionName, weather: { temp, weatherCode, isDay, precipitationProbability }, advisories: [{ type, level, title }] }], commuteWindows: [{ start, end }] }` |
| `PUT /api/v1/geo/favorites` | Body `{ regionCodes: [...] }` (thay toàn bộ, bỏ mã trùng): mã tỉnh lạ → 400 `geo.favorites.region.invalid`, quá `app.geo.max-favorites` → 400 `geo.favorites.tooMany`; trả như GET |
| `PUT /api/v1/geo/favorites/commute` | Body `{ windows: [{ start: "07:00", end: "09:00" }] }` (1 tới `app.advisory.commute.max-windows` khung, start < end, sai → 400 `advisory.commute.invalid`); trả như GET |

Dữ liệu người dùng nằm ở `user_preferences` (`_id` = userId dạng chuỗi): service1 chỉ `$set` `watchedRegionCodes`,
`commuteWindows`, `updatedAt`. Tham số (`AppProperties.AdvisoryProps`, mặc định trong ngoặc): `app.advisory.forecast-cron`
(`0 10 * * * *`), `forecast-slot` (60m), `horizon-hours` (48), `forecast-service.*` (xem trên), `cache-ttl` (5m),
`heat.threshold` (35), `cold.threshold` / `min-hours` (13 / 24),
`heavy-rain.warning` / `danger` / `window-hours` / `wet-hour-min` (50 / 100 / 24 / 0.1),
`strong-wind.warning-force` / `danger-force` / `min-hours` (6 / 8 / 1), `fog.visibility` / `min-hours` (1000 / 1),
`commute.windows` (`07:00-09:00`, `17:00-19:00`), `commute.max-windows` (3), `commute.notify-probability` (60: ngưỡng gửi
thông báo `RAIN_ALERT` do nhóm chọn, không phải phân loại khí tượng), `rough-sea.min-hours` (1; ngưỡng sóng `app.marine.warning-height` /
`danger-height`); ngưỡng bão / lũ ở `app.storm.*` / `app.flood.*`. service1 đọc thêm từ service2 các trường `dewPoint` (chỉ khi
thiếu mới tính Magnus), `windGusts`, `cape`, `snowfallCm`, `isDay` (luật cảnh báo hiện không dùng `cape`,
`snowfallCm`). Job biển / bão / lũ ghi xong thì đánh giá lại
cảnh báo ngay;
`app.geo.max-favorites` (10).

### service1: chất lượng không khí

Nguồn: Open-Meteo Air Quality API (`app.air-quality.url`, dữ liệu CAMS, miễn phí, ghi công "Open-Meteo / CAMS") tại tâm tỉnh
(cùng điểm với thời tiết hiện tại của tỉnh, `component/UnitCatalog`), múi giờ `app.weather.timezone`. Mỗi lần gọi lấy
`max-hours + 1` giờ từ giờ hiện tại, 15 biến theo giờ: `us_aqi`, `us_aqi_pm2_5` / `_pm10` / `_ozone` / `_nitrogen_dioxide` /
`_sulphur_dioxide` / `_carbon_monoxide` (chỉ số thành phần, để biết chất chi phối), `pm2_5`, `pm10`, `ozone`, `nitrogen_dioxide`,
`sulphur_dioxide`, `carbon_monoxide`, `dust`, `uv_index`. CAMS dự báo khoảng 4–5 ngày, giờ xa hơn Open-Meteo trả null và bị bỏ.
Chuỗi của từng tỉnh cache ở Hazelcast `air-quality` (khóa = mã tỉnh, TTL `stale-ttl`): còn mới (`cache-ttl`) thì dùng luôn,
hết hạn thì một luồng gọi Open-Meteo cho mỗi tỉnh; Open-Meteo lỗi thì trả bản cũ (`stale: true`) và không gọi lại tỉnh đó
trong `retry-after-failure`, không còn bản nào → 503 `airQuality.unavailable`.

| Endpoint | Ghi chú |
|---|---|
| `GET /api/v1/map/air-quality/{regionCode}?hours=24` | Public. `{ regionCode, regionName, generatedAt, source: "Open-Meteo (CAMS)", stale, current: { time, aqi, level, levelLabel, dominantPollutant, pm25, pm10, o3, no2, so2, co, dust, uvIndex }, hourly: [{ time, aqi, level, pm25, pm10, o3, uvIndex }] }`. `hours`: số giờ từ giờ hiện tại (mặc định `default-hours`, lớn hơn `max-hours` → `max-hours`, nhỏ hơn 1 → 1, không phải số → 400 `error.param.invalid`). `aqi` theo thang US AQI do mô hình CAMS tính (không phải VN_AQI); `level` là mã cố định theo bảng "AQI Basics" của US EPA / AirNow: `GOOD` (≤ 50, Good) / `MODERATE` (≤ 100, Moderate) / `UNHEALTHY_SENSITIVE` (≤ 150, Unhealthy for Sensitive Groups) / `UNHEALTHY` (≤ 200, Unhealthy) / `VERY_UNHEALTHY` (≤ 300, Very Unhealthy) / `HAZARDOUS` (≥ 301, Hazardous), `levelLabel` dịch theo `Accept-Language`; `dominantPollutant` = chất có chỉ số US AQI thành phần lớn nhất (`pm2_5`, `pm10`, `ozone`, `nitrogen_dioxide`, `sulphur_dioxide`, `carbon_monoxide`); nồng độ µg/m³ (kể cả CO, như Open-Meteo trả); `generatedAt` = lúc lấy dữ liệu từ nguồn. Tỉnh lạ → 404 `boundary.province.notFound`; nguồn lỗi và không có bản cũ → 503 `airQuality.unavailable` |

Tham số (`AppProperties.AirQualityProps`, mặc định trong ngoặc): `app.air-quality.url`
(`https://air-quality-api.open-meteo.com/v1/air-quality`), `connect-timeout` (3s), `timeout` (8s, không thử lại vì gọi trong
request), `cache-ttl` (60m), `stale-ttl` (6h), `retry-after-failure` (1m), `default-hours` (24), `max-hours` (72),
`levels.good` / `moderate` / `unhealthy-sensitive` / `unhealthy` / `very-unhealthy` (50 / 100 / 150 / 200 / 300: cận trên tính cả
cận của từng mức, lớn hơn là `HAZARDOUS`).

### service1: dự báo lưới, 12 lớp bản đồ, thanh thời gian 24 giờ

Job `WeatherScheduler.gridForecastJob` (`app.weather.grid-forecast-cron`, mặc định `0 5 */3 * * *`; thay job lưới "hiện tại"
mỗi giờ trước đây) gọi Open-Meteo `/v1/forecast` (POST gộp tối đa `max-locations-per-request` tọa độ) cho 139 điểm lưới (gồm 2
điểm biển Hoàng Sa / Trường Sa, `cell_selection=sea`) + 34 điểm tỉnh (cùng tọa độ job tỉnh), 16 biến theo giờ (`temperature_2m
apparent_temperature relative_humidity_2m dew_point_2m precipitation precipitation_probability cloud_cover wind_speed_10m
wind_direction_10m wind_gusts_10m pressure_msl visibility uv_index cape weather_code is_day`), `past_hours` 1 + `forecast_hours`
48; upsert `weather_grid_forecast` theo (`pointId`, `time`) và ghi giá trị giờ hiện tại của điểm lưới vào `weather_grid_data`.
Ảnh chụp lưới hiện tại (lớp cấp xã, bản đồ nhiệt, reverse geocode) lấy giờ hiện tại của `weather_grid_forecast`, thiếu thì bản mới
nhất của `weather_grid_data`. Job tỉnh 15 phút giữ nguyên. Đơn vị service1: gió km/h, khí áp hPa (mực nước biển), tầm nhìn km.

Lớp (`weather_layer_configs` / `DefaultLayerCatalog`, khóa không phân biệt hoa thường, tên dịch qua `map.layer.<key>.label`):
`temp` (°C), `cloud` (%), `wind` (km/h, kèm hướng + u / v), `rain` (mm, kèm xác suất), `humidity` (%), `pressure` (hPa),
`visibility` (km), `uv` (chỉ số), `dewPoint` (°C), `gusts` (km/h, kèm hướng), `thunder` (CAPE J/kg), `feelsLike` (°C). Cấp tỉnh
không có `time`: 4 lớp đầu dùng số liệu 15 phút (`region_weather_current`), lớp mới dùng dự báo của điểm tỉnh tại giờ hiện tại.

| Endpoint | Ghi chú |
|---|---|
| `GET /api/v1/map/weather?layer=&level=&province=&time=` | Như trước + `time` (tùy chọn): giờ ISO-8601 (`2026-10-07T15:00:00+07:00`, `...Z` hoặc giờ địa phương `2026-10-07T15:00`; làm tròn xuống đầu giờ) trong [giờ hiện tại − `app.weather.time-past-grace` (1h), giờ hiện tại + `app.weather.timeline-hours` − 1 (23h)]; sai định dạng → 400 `weather.time.invalid`, ngoài khoảng → 400 `weather.time.outOfRange`. Response thêm `time` (giờ đang hiển thị, ISO +07:00); với dự báo `observedAt` = giờ dự báo, `stale` khi lượt phát hành cũ hơn `app.weather.forecast-stale-after` (270m). Mỗi `values[]` có thêm `extra` (từ 9/12, bỏ nếu rỗng): chỉ số đi kèm theo lớp (`WeatherLayers.EXTRAS`) – temp: `feelsLike, humidity`; feelsLike: `temp, humidity`; wind: `windGusts`; gusts: `windSpeed`; humidity: `temp, dewPoint`; dewPoint: `temp, humidity`; cloud: `precipitationProbability`; uv: `cloudCover` (cùng đơn vị với `/map/weather/all`) |
| `GET /api/v1/map/weather/grid?layer=&time=` | Bản đồ nhiệt giờ hiện tại hoặc giờ `time` (kiểm tra như trên), response thêm `time` |
| `GET /api/v1/map/weather/times` | `{ issuedAt, current, times: [...] }` (ISO +07:00): lượt phát hành mới nhất, giờ hiện tại, các giờ từ hiện tại tới giờ dự báo xa nhất (tối đa `app.weather.timeline-hours` = 24; job lưới vẫn lấy 48 giờ để giữa hai lượt 3 giờ thanh thời gian luôn đủ 24 giờ) |

### service1: biển, bão, lũ sông

Không gọi nguồn ngoài trong request (chỉ đọc MongoDB); job ghi xong thì đánh giá lại cảnh báo. Hoàng Sa, Trường Sa thuộc Việt
Nam (Đà Nẵng, Khánh Hòa); tên vùng biển dùng "Biển Đông" / "East Sea".

| Endpoint | Ghi chú |
|---|---|
| `GET /api/v1/map/marine` | `{ generatedAt, source: "Open-Meteo Marine", points: [{ id, name, provinceCode, kind, lat, lon, time, waveHeight, waveDirection, wavePeriod, windWaveHeight, swellWaveHeight, swellWaveDirection, swellWavePeriod, seaSurfaceTemperature, currentVelocity, currentDirection, seaLevel, seaState, warning }] }` giờ hiện tại của 29 điểm: `kind` `COAST` (ngoài khơi 21 tỉnh ven biển, `name` = tên tỉnh) / `SEA` (Vịnh Bắc Bộ, Bắc / Giữa / Nam Biển Đông, Hoàng Sa, Trường Sa, Côn Đảo, Vịnh Thái Lan; `name` dịch theo `marine.point.<nameKey>`). Đơn vị: sóng m, chu kỳ s, hướng độ, nước °C, dòng chảy m/s, mực nước m. `seaState` (bảng WMO mã 3700, giá trị đúng cận thuộc mã thấp hơn): `CALM` ≤ 0,1, `SMOOTH` ≤ 0,5, `SLIGHT` ≤ 1,25, `MODERATE` ≤ 2,5, `ROUGH` ≤ 4, `VERY_ROUGH` ≤ 6, `HIGH` ≤ 9, `VERY_HIGH` ≤ 14, `PHENOMENAL`; `warning` null / `WARNING` (> 2,5 m) / `DANGER` (> 4 m) |
| `GET /api/v1/map/marine/{id}?hours=72` | `{ point: { id, name, provinceCode, kind, lat, lon }, generatedAt, source, hourly: [{ time, waveHeight, ..., seaState, warning }], daily: [{ date, waveHeightMax, waveDirectionDominant, wavePeriodMax }] }`; `hours` mặc định 72, tối đa 168; điểm lạ → 404 `marine.point.notFound` |
| `GET /api/v1/map/marine/nearest?province=<mã>&hours=` | Như `/{id}` của điểm `COAST` của tỉnh; tỉnh không giáp biển → `data` null; tỉnh lạ → 404 `boundary.province.notFound` |
| `GET /api/v1/map/storms?days=7` | `{ generatedAt, source: "GDACS (EC-JRC/UN)", storms: [{ id, name, alertLevel, active, category, maxWindKmh, affectsVietnam, nearestDistanceKm, startedAt, updatedAt, position: { time, lat, lon, windKmh, category }, track: [{ time, lat, lon, windKmh, category, forecast }], cone }] }`: bão có đường đi qua 95–140°E, 0–30°N còn hoạt động hoặc tan trong `days` ngày (mặc định 7, tối đa 30), mới nhất trước. `category` theo cấp Beaufort (bảng Met Office) của gió duy trì (bão: lớn nhất đã đạt; điểm đường đi: gió của điểm), tính khi trả, không lưu DB: `LOW` dưới cấp 6, `TROPICAL_DEPRESSION` cấp 6–7 (áp thấp nhiệt đới), `STORM` từ cấp 8 (bão) theo QĐ 18/2021/QĐ-TTg; không chia bão mạnh / siêu bão (chưa kiểm chứng bảng cấp của văn bản). `affectsVietnam`: còn hoạt động và vị trí hiện tại / dự báo cách đất liền, Hoàng Sa, Trường Sa ≤ `app.storm.affect-km` (500) hoặc đi vào Biển Đông; `nearestDistanceKm` theo vị trí hiện tại + dự báo (bão đã tan: cả đường đi); `cone` = nón dự báo (GeoJSON geometry) hoặc null |
| `GET /api/v1/map/storms/{id}` | Một phần tử như trên (`id` = eventid GDACS); id lạ → 404 `storm.notFound` |
| `GET /api/v1/map/floods` | `{ generatedAt, source: "Open-Meteo (GloFAS)", stations: [{ id, name, river, provinceCode, lat, lon, today: { date, discharge }, level, peak: { date, discharge, level }, thresholds: { p50, p90, p98 } }] }` (m³/s): 23 trạm sông chính; `level` `NORMAL` (< P90) / `HIGH` (≥ P90) / `VERY_HIGH` (≥ P98), null khi chưa có ngưỡng; `peak` = ngày lưu lượng lớn nhất trong 7 ngày tới. Mức là **tương đối** theo khí hậu 3 năm của trạm, không phải báo động BĐ1-BĐ3 |
| `GET /api/v1/map/floods/{id}?days=30` | `{ station: { id, name, river, provinceCode, lat, lon, level, thresholds }, generatedAt, source, daily: [{ date, discharge, dischargeMax, dischargeMin, forecast }] }`: 7 ngày qua + `days` ngày tới (mặc định / tối đa 30); `dischargeMax` / `dischargeMin` của dự báo tổ hợp; trạm lạ → 404 `flood.station.notFound` |

Nguồn & job (tham số ở `AppProperties.MarineProps` / `StormProps` / `FloodProps`, cả hai bản `application.yml`):

- **Biển** (`app.marine.*`): Open-Meteo Marine `POST https://marine-api.open-meteo.com/v1/marine`, 11 biến theo giờ + 3 theo ngày,
  `forecast_days` 7; job `0 15 */3 * * *` ghi đè `marine_forecasts` (một bản ghi một điểm, TTL 2 ngày). Điểm và tọa độ ở
  `app.marine.points` (đã kiểm tra live: cả 29 điểm có đủ số liệu).
- **Bão** (`app.storm.*`, không tốn hạn mức Open-Meteo): GDACS event list
  `GET https://www.gdacs.org/gdacsapi/api/events/geteventlist/SEARCH?eventlist=TC&fromDate=&toDate=&alertlevel=Green;Orange;Red`
  (không truyền `alertlevel` thì GDACS chỉ trả Orange / Red; không có sự kiện → HTTP 204) + đường đi / nón dự báo của lượt mới
  nhất `GET https://www.gdacs.org/datareport/resources/TC/<eventid>/geojson_<eventid>_<episodeid>.geojson` (feature Point
  `Point_<n>`: `latitude`, `longitude`, `windspeed` km/h, `trackdate` `dd/MM/yyyy HH:mm:ss` UTC, `polygonlabel` "previous position"
  = quá khứ, điểm đầu tiên không phải quá khứ = vị trí hiện tại, sau đó là dự báo; feature `Poly_Cones` = nón dự báo; lượt không
  có → HTTP 403). API hình học `GET https://www.gdacs.org/gdacsapi/api/polygons/getgeometry?eventtype=TC&eventid=&episodeid=`
  chỉ có vòng tròn vị trí / đoạn đường đi (không có gió từng điểm) nên không dùng. Job `0 */30 * * * *` ghi đè
  `tropical_cyclones` (TTL 60 ngày), lượt GDACS không đổi thì không tải lại đường đi. Ghi công "GDACS (EC-JRC/UN)".
- **Lũ sông** (`app.flood.*`): Open-Meteo Flood API `GET https://flood-api.open-meteo.com/v1/flood` (GloFAS, ô 0,05°): job hằng ngày
  `0 30 6 * * *` lấy `river_discharge,river_discharge_max,river_discharge_min`, `past_days` 7, `forecast_days` 30 → `river_discharge`
  (TTL 7 ngày); job ngưỡng `0 40 */4 * * *` tính P50 / P90 / P98 từ 3 năm `river_discharge` (`start_date` / `end_date`, ~78 lượt
  gọi / trạm) cho `threshold-batch` (1) trạm mỗi lượt, lưu `river_stations.thresholds`, tính lại sau 365 ngày. Tọa độ trạm đã dò
  một lần (ô có lưu lượng trung bình lớn nhất trong ±0,15° quanh điểm gốc, ghi chú trong cấu hình kèm lưu lượng tham chiếu).

### service1: thông báo

Route gateway `/api/v1/notifications/**` → service1, **không** nằm trong `gateway.security.public-paths`: bắt buộc access token;
service1 tự kiểm tra JWT (security-common, xem "Xác thực trong từng service"): thiếu / sai token → 401 `error.unauthorized`,
broadcast không phải ADMIN → 401 `error.forbidden`. Người dùng chỉ được biết qua `sub` của token; danh sách người nhận lấy từ dữ
liệu của service1 (`user_preferences`, `user_location_contexts`), không gọi authen-service.

Lớp: `NotificationController` → `NotificationService` (đọc / đánh dấu / xóa, nhận lười thông báo hệ thống),
`NotificationSettingsService`, `NotificationBroadcastService`, `NotificationDispatchService` (sinh thông báo),
`DeviceService` (thiết bị nhận thông báo đẩy), `PushNotificationService` (đẩy qua FCM, client `FcmClient`) (+ `impl/`);
model `NotificationEvent`, `UserNotification`, `NotificationSetting` (@Document), `NotificationPreference` (nhúng
`user_preferences.notifications`), `NotificationSettings`, `QuietHours`, `DailyOutlook`, enum `NotificationType`,
`NotificationScope`, `NotificationAudience`, `NotificationChannel`; `NotificationEventRepository` / `UserNotificationRepository`
/ `NotificationSettingRepository` (+ `Custom`/`CustomImpl`: bulk upsert theo `dedupeKey` / (`userId`, `eventId`)); mapper
`NotificationMapper`; component `NotificationTexts` (dịch `messageKey` + `params`); util `UserHeaderUtils`, `PagingUtils`;
constant `UserHeaders`.

**Lưu trữ** (`weather_db`, script `database/mongodb/02_init_weather_db.js`):
- `notification_events`: một sự kiện dùng chung, `dedupeKey` unique (`ADVISORY:<loại cảnh báo>:<tỉnh>:<ngày bắt đầu>:<level>`,
  `RAIN:<tỉnh>:<ngày>:<HH:mm-HH:mm>`, `DAILY:<tỉnh>:<ngày>`, `SYSTEM:<uuid>`), `title` / `content` tiếng Việt, `messageKey` +
  `params` (API dịch lại theo `Accept-Language`: khóa `<messageKey>.title` / `.content`; phần tử `params` là giá trị hoặc khóa lồng
  `{ key, args }`, vd. tiêu đề cảnh báo `advisory.heatExtreme.title`), `audience` `ALL` | `REGION`, `link` (FE
  `/forecast?region=<mã>`), `createdBy`, `expiresAt` = hết hiệu lực + `app.notification.retention` (TTL).
- `user_notifications`: (`userId`, `eventId`) unique, `isRead`, `readAt`, `deliveredAt`, `deleted` (ẩn khỏi danh sách, giữ bản
  ghi để job không tạo lại), `type` / `eventCreatedAt` / `expiresAt` chép từ sự kiện (lọc, sắp, TTL dọn cùng sự kiện).
- Cài đặt: bật / tắt từng loại ở `notification_settings` (mỗi loại một dòng, `channel` `IN_APP`, `regionCode` null); phần chung ở
  `user_preferences.notifications` (`enabled`, `scope`, `minLevel`, `quietHours`, `createdAt` = lần lưu đầu); vị trí mặc định ở
  `user_preferences.defaultRegionCode`. Chưa lưu thì dùng `app.notification.defaults`: bật; `SEVERE_WEATHER`,
  `TEMPERATURE_ALERT`, `RAIN_ALERT`, `SYSTEM` bật, `DAILY_SUMMARY` tắt; `FAVORITES`; `WARNING`; giờ yên lặng tắt `22:00`–`06:00`.

**Sinh thông báo** (`WeatherScheduler`: sau mỗi lượt làm mới cảnh báo và sau job biển / bão / lũ; bản tin sáng theo
`app.notification.daily-summary-cron` + khóa `job_locks`; chạy lại không tạo trùng nhờ `dedupeKey` và (`userId`, `eventId`)):
- Người nhận: userId có `user_preferences` hoặc `user_location_contexts`. Vị trí mặc định = `defaultRegionCode` → vị trí gần nhất
  (`POST /api/v1/geo/my-location`) → tỉnh yêu thích đầu tiên → không có (bỏ qua người dùng). Vùng quan tâm: `FAVORITES` = các tỉnh
  yêu thích + vị trí mặc định, `DEFAULT` = chỉ vị trí mặc định.
- Cảnh báo đang / sắp hiệu lực (bắt đầu trong `advisory-lead`, `level` ≥ `minLevel`) ở vùng quan tâm: `TEMPERATURE_ALERT` (`HEAT`,
  `COLD_SEVERE`), `SEVERE_WEATHER` (mưa to, gió mạnh, bão, lũ, sóng lớn, sương mù — INFO nên chỉ khi `minLevel` =
  `INFO`). Một sự kiện mỗi loại cảnh báo / tỉnh / ngày bắt đầu / mức: mức tăng (WARNING → DANGER) được báo, đã có
  mức cao hơn thì không báo mức thấp hơn.
- `RAIN_ALERT` (INFO): khung giờ đi làm của người dùng (hoặc mặc định) tại vị trí mặc định, bắt đầu trong `rain-lead`, xác suất mưa lớn
  nhất ≥ `app.advisory.commute.notify-probability` (60 %) → một thông báo mỗi khung mỗi ngày. `DAILY_SUMMARY` (INFO): nhiệt độ thấp / cao, khả năng mưa, lượng mưa, cảnh báo nổi bật hôm nay
  của vị trí mặc định (chuỗi dự báo service2), một sự kiện mỗi tỉnh mỗi ngày.
- Tắt tổng / tắt loại → không tạo; giờ yên lặng (giờ Việt Nam, `start` > `end` là qua nửa đêm) → không tạo mức < DANGER (lượt sau
  ngoài giờ yên lặng sẽ tạo nếu còn hiệu lực; bản tin sáng rơi vào giờ yên lặng thì bỏ ngày đó).
- `SYSTEM` (ADMIN gửi, `audience` `ALL`): `user_notifications` tạo lười khi người dùng lấy danh sách / đếm, cho người bật tổng +
  `SYSTEM`, sự kiện còn hạn, tạo sau lần đầu lưu cài đặt hoặc trong `system-lookback`, giờ yên lặng chỉ nhận DANGER.

| Endpoint | Ghi chú |
|---|---|
| `GET /api/v1/notifications?status=all\|unread&type=&page=0&size=20` | `{ items: [{ id, type, severity, title, content, regionCode, regionName, link, createdAt, isRead }], unreadCount, page, size, total }`: mới nhất trước; `id` = id sự kiện; `title` / `content` dịch theo `Accept-Language` (thông báo hệ thống: nguyên văn); `status` khác → 400 `notification.status.invalid`, `type` khác 5 loại → 400 `notification.type.invalid`; `size` kẹp trong [1, `max-page-size`] |
| `GET /api/v1/notifications/unread-count` | `{ unreadCount }` |
| `POST /api/v1/notifications/{id}/read` | Một phần tử như trên (đã đọc, `readAt` = lần đầu); không có / đã xóa / của người khác → 404 `notification.notFound` |
| `POST /api/v1/notifications/read-all` | `{ updated }` |
| `DELETE /api/v1/notifications/{id}` | 200 `{ success, code: "notification.deleted", message }`; không có → 404 |
| `GET /api/v1/notifications/settings` | `{ enabled, types: { SEVERE_WEATHER, TEMPERATURE_ALERT, RAIN_ALERT, DAILY_SUMMARY, SYSTEM }, scope: FAVORITES\|DEFAULT, minLevel: INFO\|WARNING\|DANGER, quietHours: { enabled, start: "HH:mm", end: "HH:mm" }, defaultRegionCode }` (không ghi gì) |
| `PUT /api/v1/notifications/settings` | Cùng body; loại không gửi giữ giá trị hiện tại; lỗi: 400 `error.validation` (thiếu trường, `scope` / `minLevel` / giờ sai), `notification.settings.type.invalid`, `notification.settings.quietHours.invalid` (bật mà `start` = `end`), `notification.settings.defaultRegion.invalid` (không phải mã tỉnh; null / rỗng = bỏ chọn); trả như GET |
| `POST /api/v1/notifications/broadcast` | Chỉ ADMIN. Body `{ title, content, severity, link?, expiresInHours? }` → `{ id, createdAt }` (code `notification.broadcast.sent`); `link` là đường dẫn FE bắt đầu bằng `/`; lỗi `notification.broadcast.*` |
| `GET /api/v1/notifications/broadcasts?page=&size=` | Chỉ ADMIN. `{ items: [{ id, title, content, severity, link, createdAt, expiresAt, createdBy }], page, size, total }` |
| `POST /api/v1/notifications/devices` | App mobile đăng ký nhận thông báo đẩy. Body `{ token, platform: ANDROID\|IOS\|WEB, locale?: vi\|en, appVersion? }` (token = FCM registration token) → `{ platform, locale, appVersion, registeredAt, lastSeenAt, pushAvailable }` (`pushAvailable` false = máy chủ chưa cấu hình Firebase). Gọi sau khi đăng nhập và mỗi lần mở app / khi token đổi; token đang thuộc người khác thì chuyển sang người này; giữ tối đa 10 thiết bị / người |
| `DELETE /api/v1/notifications/devices/{token}` | Bỏ thiết bị (gọi **trước** khi đăng xuất); không có / của người khác vẫn 200 `notification.device.unregistered` |

**Thông báo đẩy (FCM)**: mỗi thông báo **mới** tạo cho người dùng (sau khi đã qua cài đặt / giờ yên lặng ở trên) và mỗi thông báo
hệ thống (người bật `SYSTEM`, ngoài giờ yên lặng trừ DANGER) được đẩy tới mọi thiết bị của người đó (`PushNotificationService`,
chạy nền, không chặn job / API). Nội dung dịch theo `locale` của thiết bị; `data` = `{ eventId, type, severity, link, regionCode }`
(app mở đúng màn hình; `eventId` dùng cho `POST /{id}/read`); WARNING / DANGER gửi ưu tiên cao. FCM báo token không còn hợp lệ
(gỡ app, `UNREGISTERED`, sai dự án) thì xóa thiết bị. Collection `user_devices` (token unique, TTL 60 ngày theo `lastSeenAt`).
Client `FcmClient` gọi FCM HTTP v1 bằng khóa service account (ký JWT RS256 lấy access token của Google, không thêm SDK Firebase).
Cấu hình: biến môi trường `FIREBASE_CREDENTIALS_FILE` = đường dẫn file JSON khóa service account (Firebase console → Project
settings → Service accounts → *Generate new private key*; **không commit**), `FIREBASE_PROJECT_ID` (trống = lấy trong file),
`FCM_ANDROID_CHANNEL_ID` (tùy chọn), `PUSH_ENABLED`; tham số `app.notification.push.*` (`device-ttl` 60d, `max-devices-per-user` 10,
`threads` 2, `queue-capacity` 1000, `timeout` 10s). Thiếu file khóa: đăng ký thiết bị vẫn chạy, chỉ không gửi.

Tham số (`AppProperties.NotificationProps`, cả hai bản `application.yml`, mặc định trong ngoặc): `app.notification.dispatch-enabled`
(true), `daily-summary-cron` (`0 30 6 * * *`), `daily-summary-slot` (24h), `retention` (7d), `advisory-lead` (48h), `rain-lead`
(12h), `system-lookback` (7d), `forecast-link` (`/forecast?region=`), `default-page-size` / `max-page-size` (20 / 100),
`broadcast.title-max-length` / `content-max-length` / `link-max-length` / `default-expires-in-hours` / `max-expires-in-hours`
(200 / 2000 / 500 / 72 / 720), `defaults.*` (cài đặt mặc định ở trên).

## Hạn mức Open-Meteo

Gói miễn phí: **10.000 lượt / ngày** (thêm 5.000 / giờ, 600 / phút), tính theo IP chung của mọi service. Một lượt = 1 điểm × tối đa
10 biến × tối đa 14 ngày; nhiều hơn tính phân số (15 biến = 1,5 lượt; 37 ngày = 2,64 lượt; 3 năm = 78,3 lượt). Mục tiêu ước tính
≤ ~8.500 lượt / ngày.

| Job | Service | Lịch | Điểm × trọng số | Lượt / ngày |
|---|---|---|---|---|
| Thời tiết hiện tại 34 tỉnh + 2 đặc khu | service1 | 15 phút (96 lượt) | 36 × 1 (10 biến `current`) | 3.456 |
| Dự báo lưới + điểm tỉnh | service1 | 3 giờ (8 lượt) | 173 × 1,6 (16 biến, 49 giờ) | 2.214 |
| Biển | service1 | 3 giờ (8 lượt) | 29 × 1,4 (14 biến, 7 ngày) | 325 |
| Lũ sông (lưu lượng) | service1 | hằng ngày | 23 × 2,64 (3 biến, 37 ngày) | 61 |
| Ngưỡng lũ (một lần, tính lại sau 365 ngày) | service1 | 4 giờ, 1 trạm / lượt | 23 × 78,3 ≈ 1.800 rải ~4 ngày | ~470 trong 4 ngày đầu, sau đó 0 |
| Chất lượng không khí (theo yêu cầu, cache 60 phút) | service1 | khi có người xem | ≤ 34 tỉnh × 1,5 (15 biến) × 24 | thường ~300, tối đa 1.224 |
| Bão GDACS | service1 | 30 phút | không dùng Open-Meteo | 0 |
| Cảnh báo (đọc dự báo của service2) | service1 | 1 giờ | qua API service2, không gọi Open-Meteo | 0 |
| Dự báo tỉnh (`refresh-window` 180m) | service2 | ≤ 8 lượt / tỉnh | 34 × 6,4 (64 biến, 10 ngày) | ≤ 1.741 |
| Dự báo xã được xem (`commune-refresh-window` 360m) | service2 | ≤ 4 lượt / xã | N × 6,4 × 4 | 25,6 × N |
| Quan trắc (archive, 6 giờ) | service2 | 4 lượt | 34 × 2 | 272 |
| **Tổng** | | | | **≈ 8.370 + 25,6 × N** (AQ ~300); tối đa ~9.290 + 25,6 × N khi AQ đủ 34 tỉnh mỗi giờ; +470 trong 4 ngày đầu |

Lượt job tỉnh / lưới thất bại (Open-Meteo mất kết nối) được chạy lại sau `app.weather.job-retry-delay` (3 phút), tối đa
`app.weather.job-retries` (2) lần trong cùng lượt. Request không kết nối được thì nguồn không tính lượt; chỉ phát sinh thêm khi một
phần request của lượt đã thành công (job lưới: tối đa ~2 × 160 lượt mỗi lần hỏng).

Job lưới mỗi giờ trước đây (139 × 24 = 3.336 lượt / ngày) đã bỏ. Khi cần dư địa: giảm job tỉnh xuống 30 phút (−1.728),
tăng `app.air-quality.cache-ttl`, hoặc giãn `app.flood.threshold-cron`. Dò tọa độ trạm sông (một lần, 07/10/2026) dùng ~1.280 lượt.

Các service khác (cùng quy ước, chỉ có package cần dùng):

```
authen-service/    controller/ AuthController, AdminController · service/ AuthService, TokenService, OtpService,
                   SocialLoginService, UserProfileService, SmsSender, AdminUserService, AuditLogService (+ impl/) ·
                   mapper/ UserMapper, SocialAccountMapper, AuditLogMapper · client/ TwilioClient ·
                   security/ OAuth2 success/failure handler, RestAuthenticationEntryPoint, RestAccessDeniedHandler,
                   AdminAuthorizationManager · model/ (+ AuditLog, AuditEvent, enum AuditAction, AuditResult, LoginMethod,
                   Permission), repository/ (+ AuditLogRepository), dto/ · constant/ AuditKeys, HttpHeaderNames, TimeZones ·
                   util/ HashUtils, PhoneUtils, MongoErrorUtils, SearchUtils, RequestUtils, PagingUtils, TimeUtils, AuditUtils ·
                   config/ AppProperties, SecurityConfig, HttpClientConfig, MongoIndexInitializer
api-gateway/       security/ JwtAuthGlobalFilter · component/ GatewayMessages (message i18n theo Accept-Language) ·
                   config/ GatewayI18nConfig, GatewayI18nProperties, GatewaySecurityProperties
hazelcast-service/ controller/ CacheController · service/ CacheAdminService (+ impl/) · dto/response/ ·
                   security/ AdminGuard · config/ HazelcastMemberConfig, HazelcastMemberProperties
```

### authen-service: quản trị người dùng & nhật ký

api-gateway để `/api/v1/auth/**` public nên authen-service tự bảo vệ `/api/v1/auth/admin/**` (`SecurityConfig.ADMIN_BASE`,
`security/AdminAuthorizationManager`): access token phải có vai trò `ADMIN` (`JwtAuthenticationFilter` của security-common gắn
`ROLE_<vai trò>`) **và** tài khoản trong DB vẫn `ACTIVE` + còn `ADMIN` (gỡ quyền / khóa có hiệu lực ngay dù token cũ chưa hết hạn).
Không có / sai token → 401 `error.unauthorized`; token hết hạn → 403 `auth.token.expired`; không đủ quyền → 401
`error.forbidden` (`RestAccessDeniedHandler`, theo
`Accept-Language`). Danh sách trả `{ items, page, size, total }` (`page` từ 0; `size` mặc định `app.admin.default-page-size`,
kẹp về [1, `max-page-size`]).

| Endpoint | Ghi chú |
|---|---|
| `GET /api/v1/auth/admin/users?q=&role=&status=&page=0&size=20&sort=createdAt,desc` | `items: [{ id, fullName, email, phone, organization, avatarUrl, roles, status, emailVerified, phoneVerified, providers (GOOGLE / MICROSOFT), lastLoginAt, createdAt, lockReason, lockedAt }]`. `q` (tối đa `max-query-length`): một phần họ tên **không phân biệt hoa thường / dấu tiếng Việt** (regex dựng từ các biến thể có dấu, không cần trường bỏ dấu), một phần email, SĐT theo chữ số (`0353 000 001` khớp `+84353000001`; chỉ khi `q` giống SĐT) hoặc đúng id. `sort`: `createdAt` / `lastLoginAt` / `fullName` (collation `vi`) / `email` / `status` + `asc` / `desc`, sai → 400 `admin.sort.invalid`; `role` / `status` sai → 400 `error.param.invalid` |
| `GET /api/v1/auth/admin/users/{id}` | Một phần tử như trên; không có → 404 `auth.user.notFound` |
| `POST /api/v1/auth/admin/users` | Body `{ fullName, email?, phone?, organization?, roles: [...], password }` → 201 + người dùng. Thiếu cả email lẫn SĐT → 400 `admin.user.identifierRequired`; mật khẩu cùng quy tắc đăng ký; trùng → 409 `auth.email.exists` / `auth.phone.exists` |
| `PUT /api/v1/auth/admin/users/{id}/roles` | Body `{ roles: [...] }` (thay toàn bộ, gộp trùng; vai trò giữ nguyên giữ `assignedAt` / `assignedBy`). Bỏ `ADMIN` của chính mình → 400 `admin.self.adminRemoval`; hệ thống phải còn ≥ 1 ADMIN `ACTIVE` → 409 `admin.lastAdmin`. Vai trò mới vào JWT ở lần cấp token sau (refresh ≤ 15 phút) |
| `PUT /api/v1/auth/admin/users/{id}/status` | Body `{ status: ACTIVE \| LOCKED, reason? }` (`reason` ≤ `max-lock-reason-length`, lưu `users.lockReason`). Tự khóa → 400 `admin.self.lock`; còn ≥ 1 ADMIN `ACTIVE` → 409 `admin.lastAdmin`. Khóa thu hồi mọi refresh token; đăng nhập (mật khẩu sau khi đúng mật khẩu, OTP, SSO) và refresh của tài khoản `LOCKED` → 401 `auth.account.locked`. Trạng thái không đổi thì không ghi gì |
| `GET /api/v1/auth/admin/stats` | `{ total, byRole: { USER, RESEARCHER, ADMIN }, byStatus: { ACTIVE, LOCKED }, newLast7Days, activeLast24h }` (một lượt `$facet`; cửa sổ `app.admin.new-users-window` 7d / `active-users-window` 24h) |
| `GET /api/v1/auth/admin/roles` | `{ roles: [{ role, userCount, permissions: [key...] }], permissions: [{ key, group, guest }] }`: ma trận quyền tĩnh `model/Permission` khớp phân quyền thật của FE / BE (`guest` = khách cũng dùng được); FE dịch nhãn theo `key` / `group` |
| `GET /api/v1/auth/admin/audit-logs?action=&result=&userId=&q=&from=&to=&page=0&size=20` | `items: [{ id, userId, userName, action, targetEntity, targetId, targetName, result, errorCode, before, after, ipAddress, userAgent, createdAt }]`, mới nhất trước. `q`: một phần họ tên người thực hiện / tên đối tượng (không dấu), đầu IP hoặc đúng id đối tượng. `from` / `to`: ISO-8601 (`...Z`, có offset, giờ địa phương) hoặc ngày `2026-10-09` (đầu / cuối ngày giờ Việt Nam); sai → 400 `admin.date.invalid`, `from` sau `to` → 400 `admin.date.range` |

Quy tắc "còn ≥ 1 ADMIN đang hoạt động": kiểm tra trước khi ghi và kiểm tra lại sau khi ghi (MongoDB standalone không có
transaction); hai ADMIN gỡ quyền / khóa nhau cùng lúc mà làm hệ thống hết ADMIN thì thay đổi vừa ghi được hoàn tác (409).

Nhật ký `weather_auth_db.audit_logs` (`AuditLogService.record`, ghi đồng bộ, **lỗi khi ghi chỉ log cảnh báo, không bao giờ làm
hỏng nghiệp vụ**): `LOGIN` (thành công / thất bại, `after.method` = `PASSWORD` / `OTP` / `GOOGLE` / `MICROSOFT`; thất bại có
`errorCode`, không xác định được tài khoản thì `userId` null, `userName` = email / SĐT đã nhập), `LOGOUT` (`after.allDevices`),
`REGISTER` (đăng ký mật khẩu, lần đầu OTP / SSO), `PASSWORD_CHANGE` (thành công, sai mật khẩu hiện tại), `PROFILE_UPDATE`
(`before` / `after`), `ROLE_CHANGE`, `USER_LOCK`, `USER_UNLOCK`, `USER_CREATE` (cả lần bị từ chối do quy tắc an toàn). IP = giá
trị đầu của `X-Forwarded-For` do gateway gắn (không có thì địa chỉ kết nối), User-Agent cắt còn `app.audit.max-user-agent-length`.
TTL `ttl_audit_created` = `app.audit.retention` (180d; đổi giá trị thì khởi động lại, `MongoIndexInitializer` chỉnh TTL bằng `collMod`).

### Xác thực trong từng service

Mọi service nghiệp vụ (authen-service, service1, service2, hazelcast-service, simulation-service) **tự kiểm tra access token**
bằng security-common (`JwtAuthenticationFilter`, cùng `JWT_SECRET`), không tin header `X-User-Id` / `X-User-Roles` do client gửi:
gọi thẳng vào cổng của service mà không có token hợp lệ thì chỉ là khách. Gateway chuyển nguyên header `Authorization`.

| Đường dẫn | Service | Quyền |
|---|---|---|
| `/api/v1/map/**`, `/api/v1/geo/**` (trừ favorites), `/api/v1/locations/**` (trừ recent), `/api/v1/forecast/**` | service1, service2 | Khách được; có token thì nhận diện người dùng |
| `/api/v1/notifications/**`, `/api/v1/geo/favorites/**`, `/api/v1/preferences`, `/api/v1/locations/recent/**` | service1, service2 | Đăng nhập |
| `/api/v1/notifications/broadcast(s)`, `/api/v1/cache/maps/**` | service1, hazelcast-service | ADMIN |
| `/api/v1/auth/me/**` (`/me`, `/me/audit-logs`), `/api/v1/auth/admin/**` | authen-service | Đăng nhập / ADMIN (kiểm tra cả DB) |
| `/api/v1/simulation/**`, `/api/v1/data/**` (đọc) | simulation-service | RESEARCHER hoặc ADMIN |
| `/api/v1/data/models/**`, `/api/v1/data/sources/**` (ghi) | simulation-service | ADMIN |
| `/internal/jobs/**` (service1, service2) | service1, service2 | ADMIN; gateway **không** định tuyến, chỉ simulation-service gọi qua Eureka (chuyển tiếp token của admin) |

Endpoint mới cho người dùng:

| Endpoint | Ghi chú |
|---|---|
| `GET` / `PUT /api/v1/preferences` (service1) | UC6.4: đơn vị nhiệt / gió, ngôn ngữ, giao diện, vị trí mặc định (`defaultRegionCode`) lưu theo tài khoản (`user_preferences`); `PUT` cập nhật từng phần; chi tiết [`service1/README.md`](service1/README.md) |
| `GET /api/v1/auth/me/audit-logs?action=&from=&to=&page=&size=` (authen-service) | UC6.6: nhật ký thao tác của chính người dùng (cùng định dạng với `/auth/admin/audit-logs`) |
| `GET /internal/jobs`, `POST /internal/jobs/{sourceCode}/run` (service1, service2) | Đồng bộ ngay một nguồn dữ liệu (Dữ liệu & AI → Nguồn dữ liệu): service1 `OPEN_METEO`, `OPEN_METEO_MARINE`, `OPEN_METEO_FLOOD`, `GDACS`; service2 `OPEN_METEO_ARCHIVE`. 202 `{ sourceCode, started }` (`started=false` khi vừa chạy trong `app.jobs.manual-cooldown`). Nguồn `INACTIVE` thì job định kỳ bỏ qua |

### Mã lỗi xác thực (token)

Quy ước chung cho gateway và mọi service (authen-service, service1, service2, hazelcast-service, simulation-service):
**403 CHỈ dùng khi token hết hạn** (client, kể cả app mobile, bắt 403 = hết hạn → làm mới / lấy token mới); **mọi lỗi xác thực /
phân quyền khác trả 401**, phân biệt bằng `code`. Trong code: `AppException.tokenExpired(...)` (403) chỉ cho token hết hạn, còn
lại `AppException.unauthorized(...)` (401); commons không còn factory `forbidden`.

| Trường hợp | HTTP | `code` |
|---|---|---|
| Access token **hết hạn** (đúng chữ ký, quá `exp`) | 403 | `gateway.token.expired` (gateway) / `auth.token.expired` (service) |
| Google ID token **hết hạn** (đăng nhập Google từ mobile) | 403 | `auth.google.idTokenExpired` |
| Thiếu token (đường dẫn bắt buộc đăng nhập) | 401 | `gateway.token.missing` / `error.unauthorized` |
| Token sai (chữ ký, issuer, định dạng) | 401 | `gateway.token.invalid` / `error.unauthorized` / `auth.google.idTokenInvalid` |
| Đăng nhập nhưng không đủ quyền (sai vai trò, không phải chủ sở hữu) | 401 | `error.forbidden` |
| Tài khoản bị khóa (đăng nhập, OTP, SSO, làm mới token) | 401 | `auth.account.locked` |

- api-gateway (`JwtAuthGlobalFilter`): token hết hạn trả 403 ở mọi đường dẫn, kể cả public (client làm mới token rồi gọi lại),
  trừ `gateway.security.self-authenticated-paths` (`/api/v1/auth/**`: authen-service tự kiểm tra, để đăng nhập / làm mới vẫn
  chạy khi client còn giữ token cũ). Token sai ở đường dẫn public vẫn coi là khách.
- security-common: `JwtTokenProvider.inspect` phân biệt hết hạn / sai; `JwtAuthenticationFilter` đánh dấu request
  (`JwtAuthErrors.TOKEN_EXPIRED_ATTRIBUTE`), `RestAuthenticationEntryPoint` của từng service trả 403 hoặc 401 theo dấu đó.
- Frontend (`axiosClient`): 403 có `code` hết hạn hoặc 401 → làm mới token rồi gọi lại; không làm mới được thì đăng xuất và gọi
  lại một lần như khách (trang public vẫn chạy). 401 `error.forbidden` (không đủ quyền) không làm mới token; 401
  `auth.account.locked` đăng xuất.

## App mobile (dùng chung API với web)

Gọi qua api-gateway `http://<máy chủ>:8080`, mọi đường dẫn `/api/v1/**`, header `Accept-Language: vi | en`, `Authorization:
Bearer <accessToken>` khi đã đăng nhập. Phản hồi bọc `{ success, code, message, data }`; lỗi kiểm tra dữ liệu: 400
`error.validation` (chi tiết ở `errors`). **403 = access token hết hạn** → `POST /api/v1/auth/refresh` rồi gọi lại; 401 xem `code`
(mục "Mã lỗi xác thực" ở trên).

| Màn hình | Endpoint |
|---|---|
| Đăng nhập | Google: `POST /api/v1/auth/oauth2/google/token { idToken }` ([`authen-service/README.md`](authen-service/README.md)); mật khẩu `POST /api/v1/auth/login`; OTP `POST /api/v1/auth/otp/send`, `/otp/verify`; `POST /api/v1/auth/refresh { refreshToken }`; `POST /api/v1/auth/logout { refreshToken }` |
| Tài khoản | `GET` / `PUT /api/v1/auth/me`, `POST /api/v1/auth/change-password`, lịch sử hoạt động `GET /api/v1/auth/me/audit-logs` |
| Vị trí | `GET /api/v1/locations/resolve?lat=&lon=`, `/locations/search?q=`, `/locations/{id}`; tra cứu gần đây `GET` / `POST /api/v1/locations/recent`, `DELETE /locations/recent/{locationId}` |
| Dự báo | `GET /api/v1/forecast/hourly?locationId=&hours=`, `/forecast/daily?locationId=&days=7\|10`, `/forecast/compare-yesterday?locationId=` |
| Lịch sử thời tiết | `GET /api/v1/forecast/history/hourly\|daily?locationId=&from=&to=` (cùng định dạng dự báo; [`service2/README.md`](service2/README.md) 13.5) |
| Bản đồ | `GET /api/v1/map/config`, `/map/weather` (+ `/grid`, `/times`), `/map/advisories` (+ `/{regionCode}`), `/map/air-quality/{regionCode}`, `/map/marine`, `/map/storms`, `/map/floods`, `/map/boundaries/provinces` |
| Tin thời tiết | `GET /api/v1/news/weather?limit=` (công khai, không cần token; `limit` tối đa 100) → `{ fetchedAt, sources[], items[{ id, source, title, summary, link, imageUrl, publishedAt }] }`, mới nhất trước, giữ 7 ngày (app tự nhóm theo ngày của `publishedAt`). **Bắt buộc** hiện tên báo (`source`) trên từng bài và mở bài gốc (`link`) khi bấm, không hiển thị toàn văn (điều kiện dùng RSS của báo: [`service1/README.md`](service1/README.md), mục "Tin thời tiết"); `imageUrl` có thể null |
| Yêu thích, tùy chọn | `GET` / `PUT /api/v1/geo/favorites`, `PUT /api/v1/geo/favorites/commute`, `GET` / `PUT /api/v1/preferences` |
| Thông báo | `GET /api/v1/notifications`, `/unread-count`, `POST /{id}/read`, `/read-all`, `DELETE /{id}`, `GET` / `PUT /settings`; thiết bị nhận thông báo đẩy `POST /api/v1/notifications/devices`, `DELETE /devices/{token}` (mục "service1: thông báo") |
| Trợ lý AI | `GET` / `POST /api/v1/chat/conversations`, `DELETE /chat/conversations/{id}`, `GET` / `POST /chat/conversations/{id}/messages`, `POST .../messages/{messageId}/confirm\|cancel`; lịch sử giữ 7 ngày ([`chatbot-service/README.md`](chatbot-service/README.md)) |

**Thông báo đẩy (Firebase Cloud Messaging)** – các bước:
1. Firebase console: tạo dự án (có thể gắn vào dự án Google Cloud đang dùng cho đăng nhập Google), thêm app Android (package) /
   iOS (bundle ID + khóa APNs) → `google-services.json` / `GoogleService-Info.plist` cho app.
2. Máy chủ: *Project settings → Service accounts → Generate new private key* → lưu file ngoài repo, đặt
   `FIREBASE_CREDENTIALS_FILE=<đường dẫn>` rồi khởi động lại service1 (log `Thông báo đẩy FCM: dự án ...`).
3. App: xin quyền thông báo (Android 13+ `POST_NOTIFICATIONS`, iOS), lấy token (`FirebaseMessaging.getToken()`), gọi
   `POST /api/v1/notifications/devices { token, platform, locale }` sau khi đăng nhập, mỗi lần mở app và trong `onNewToken`;
   **trước khi đăng xuất** gọi `DELETE /api/v1/notifications/devices/{token}`. Response `pushAvailable = false` nghĩa là máy chủ
   chưa làm bước 2.
4. Nhận: app ở nền thì hệ thống tự hiện `notification`; bấm vào / app đang mở thì đọc `data` (`eventId`, `type`, `severity`,
   `link`, `regionCode`) để mở màn hình (vd. dự báo của `regionCode`) và gọi `POST /api/v1/notifications/{eventId}/read`.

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
  hoặc khai báo trong Run Configuration / EnvFile của IDE. Không đặt `JWT_SECRET` thì service **không khởi động** (khóa mặc
  định trong yml công khai trên GitHub, `JwtSecretGuard`), trừ khi đặt `JWT_ALLOW_DEFAULT_SECRET=true` – chỉ cho máy dev
  (các cấu hình `.run/` của IntelliJ và test Maven đã bật sẵn).
- Biến đặt nhưng để **trống** (`JWT_SECRET=`) không lấy giá trị mặc định mà ghi đè bằng chuỗi rỗng: chỉ đặt khi có giá trị thật.
- Không dùng `SERVER_PORT` chung: Spring Boot áp biến này cho mọi service. Đổi cổng một service: `--server.port=<cổng>`.
- Tham số tinh chỉnh khác (`app.*`) và giá trị mặc định nằm trong `config/*Properties` của từng service; đổi khi chạy bằng
  `--app.weather.timeout=20s` hoặc biến môi trường theo quy tắc của Spring (`APP_WEATHER_TIMEOUT=20s`).

| Biến | Dùng ở | Ý nghĩa |
|---|---|---|
| `CONFIG_SERVER_URL`, `EUREKA_URL` | api-gateway, authen-service, hazelcast-service, service1, service2, simulation-service | Config server, Eureka |
| `EUREKA_INSTANCE_IP_ADDRESS` | mọi service đăng ký Eureka (biến chuẩn của Spring, không cần khai báo trong yml) | IP service khai báo với Eureka. Không đặt = Eureka tự dò IP (máy có card mạng ảo / VPN có thể dò ra IP của card đó). Chạy nhiều máy hoặc dò sai IP: đặt IP nội bộ của từng máy |
| `AUTH_MONGODB_URI`, `WEATHER_MONGODB_URI` | authen-service; service1, service2, simulation-service, ai-engine | MongoDB `weather_auth_db`, `weather_db` |
| `FRONTEND_URL` | authen-service | URL cụ thể của FE để redirect sau SSO |
| `CORS_ALLOWED_ORIGIN_PATTERNS` | api-gateway | Origin được gọi API (mẫu, hỗ trợ cổng `[*]`) |
| `JWT_SECRET` | authen-service, api-gateway, service1, service2, hazelcast-service, simulation-service, chatbot-service | Khóa ký JWT (tối thiểu 32 byte, ngẫu nhiên), giống nhau ở mọi service: authen-service ký, các service còn lại kiểm tra. **Bắt buộc**: còn khóa mặc định thì service không khởi động |
| `JWT_ALLOW_DEFAULT_SECRET` | như trên | `true` = cho dùng khóa mặc định công khai trong yml. **Chỉ máy dev / test**, không đặt ở production |
| `AI_ENGINE_URL`, `AI_ENGINE_API_KEY` | simulation-service (ai-engine đọc `AI_ENGINE_API_KEY`) | Địa chỉ ai-engine (mặc định `http://localhost:8090`); khóa API tùy chọn (để trống = tắt) |
| `FIREBASE_CREDENTIALS_FILE`, `FIREBASE_PROJECT_ID`, `FCM_ANDROID_CHANNEL_ID`, `PUSH_ENABLED` | service1 | Thông báo đẩy tới app mobile: đường dẫn file khóa service account Firebase (**không commit**; trống = không gửi), mục "App mobile" |
| `GOOGLE_*`, `MICROSOFT_*` | authen-service | Client SSO (cách tạo và đặt: mục "Đăng nhập Google (SSO)" bên dưới); `GOOGLE_ALLOWED_AUDIENCES`: client ID được chấp nhận cho đăng nhập Google từ app mobile (trống = client Web) |
| `SMS_PROVIDER`, `TWILIO_*` | authen-service | Gửi OTP (`console` / `twilio`). Production phải dùng `twilio` (console chỉ in mã ra log) |
| `SMS_EXPOSE_OTP` | authen-service | `true` = trả mã OTP trong response `/auth/otp/send` (`devOtp`) khi `SMS_PROVIDER=console`, để thử trên máy dev. Mặc định tắt; **không bật ở production** (ai cũng đăng nhập được bằng SĐT người khác). `.run/` đã bật sẵn |
| `HZ_CLUSTER_NAME`, `HZ_MEMBERS`, `HZ_PORT` | hazelcast-service (member), service1 (client) | Cụm Hazelcast |
| `HZ_INSTANCE_NAME`, `HZ_PUBLIC_ADDRESS` | hazelcast-service | Tên instance, địa chỉ quảng bá cho client |
| `HAZELCAST_ENABLED`, `PHOTON_ENABLED`, `NOMINATIM_ENABLED`, `WEATHER_SCHEDULER_ENABLED`, `NOMINATIM_USER_AGENT` | service1 | Bật / tắt cache cụm, nguồn geocode, mọi job nạp dữ liệu (thời tiết, biển, bão, lũ); User-Agent gọi nguồn ngoài |

### Đăng nhập Google (SSO)

Code đã có sẵn (authen-service, Spring OAuth2 Login); chỉ cần **cấu hình**. Chưa cấu hình thì `GET /api/v1/auth/providers` trả
Google `enabled: false` và nút Google trên trang đăng nhập bị vô hiệu hóa.

**1. Google Cloud Console** (https://console.cloud.google.com, mục *Google Auth Platform*):

| Mục | Việc cần làm |
|---|---|
| **Audience** | *User type* = **External**. *Publishing status* = **Testing**: chỉ Gmail trong **Test users** đăng nhập được (thêm Gmail của nhóm, giảng viên); hoặc **Publish app** để mọi Gmail đăng nhập (scope `openid` / `email` / `profile` không cần Google xét duyệt) |
| **Branding** | Điền *App name*, *User support email* |
| **Clients → Create client** | *Application type* = **Web application**; *Authorized redirect URIs* = `http://localhost:8080/api/v1/auth/login/oauth2/code/google`. Chép **Client ID** và **Client secret** ngay (secret chỉ hiện một lần lúc tạo; mất thì vào client → *Add secret*) |

**2. Biến môi trường của authen-service** (mỗi máy chạy backend tự đặt; **không** ghi vào code, `application.yml` hay
`.run/*.run.xml` vì các file này được commit). Windows (PowerShell / CMD), đặt một lần cho tài khoản người dùng:

```
setx GOOGLE_CLIENT_ID "<client-id>.apps.googleusercontent.com"
setx GOOGLE_CLIENT_SECRET "GOCSPX-<secret>"
setx FRONTEND_URL "http://localhost:5174"
```

- `FRONTEND_URL` phải đúng cổng đang chạy frontend (mặc định `npm run dev` là 5173; nhóm đang chạy `--port 5174`). Sai cổng thì
  đăng nhập Google xong bị chuyển về trang không mở được.
- Đóng hẳn rồi mở lại IntelliJ / terminal để nhận biến mới, rồi khởi động lại authen-service. Linux / macOS: `export ...`
  trong `~/.bashrc` / `~/.zshrc`, hoặc file `.env` (xem trên).
- Kiểm tra: `GET http://localhost:8080/api/v1/auth/providers` thấy `google` có `"enabled": true`.
- Client ID / secret gửi riêng cho thành viên nhóm (không đưa lên repo, nhóm chat chung). Secret lộ thì tạo secret mới
  (*Add secret*), đặt lại `GOOGLE_CLIENT_SECRET` rồi tắt secret cũ.

**3. Hoạt động**: bấm Google → Google → `.../login/oauth2/code/google` → authen-service chuyển về
`<FRONTEND_URL>/oauth2/callback#access_token=...` (token nằm ở fragment, không lên server / log).
- Gmail chưa có tài khoản → tạo tài khoản mới vai trò `USER`; trùng email với tài khoản đã có → liên kết vào tài khoản đó;
  tài khoản `LOCKED` → 401 `auth.account.locked`. Mỗi máy dùng MongoDB riêng nên tài khoản tạo ở máy nào chỉ có ở máy đó.
- Redirect URI là `localhost` nên dùng chung được cho mọi máy dev. Lên môi trường thật: thêm redirect URI theo domain thật
  (`https://<domain>/api/v1/auth/login/oauth2/code/google`), đặt `FRONTEND_URL`, `CORS_ALLOWED_ORIGIN_PATTERNS` theo domain đó.
- **App mobile**: dùng Google Sign-In native trên thiết bị, gửi Google ID token tới `POST /api/v1/auth/oauth2/google/token`
  (`{ "idToken": "..." }`), nhận cặp token như `/auth/login` (chi tiết, mã lỗi: [`authen-service/README.md`](authen-service/README.md)).
  Trên Google Cloud tạo thêm client loại **Android** (package name + SHA-1 của keystore) và / hoặc **iOS** (bundle ID) trong cùng
  project; app Android đặt `serverClientId` = client Web nên không cần cấu hình thêm ở backend; có app iOS thì đặt thêm
  `GOOGLE_ALLOWED_AUDIENCES=<client Web>,<client iOS>`. Cùng một Gmail đăng nhập web và mobile vào cùng một tài khoản.

Microsoft làm tương tự: Microsoft Entra → *App registrations* ("Any Entra ID tenant + personal Microsoft accounts"), platform
Web, redirect URI `http://localhost:8080/api/v1/auth/login/oauth2/code/microsoft`, biến `MICROSOFT_CLIENT_ID` /
`MICROSOFT_CLIENT_SECRET`.

## Chạy

Yêu cầu: JDK 17 trở lên (build nhắm Java 17, đã chạy thử trên JDK 22), MongoDB 8 tại `localhost:27017` (khởi tạo bằng
script trong `database/mongodb`).

```bash
mvn clean install            # build + chạy test toàn bộ module
```

Khởi động theo thứ tự (mỗi service chờ service trước sẵn sàng; IntelliJ: các cấu hình trong `.run/`, đã đặt
`-Djava.net.preferIPv4Stack=true`):
`service-registry` → `config-service` → `hazelcast-service` → `authen-service` → `service2` → `service1` →
`simulation-service` → `chatbot-service` (cần Ollama) → `api-gateway`, rồi `ai-engine` (Python, không bắt buộc: thiếu thì nút Chạy mô phỏng báo ai-engine chưa chạy)

```bash
java -jar service-registry/target/service-registry-1.0.0.jar
java -jar config-service/target/config-service-1.0.0.jar
# ... tương tự cho các service còn lại
cd ai-engine && .venv/Scripts/python -m app      # Linux/macOS: .venv/bin/python -m app (cài đặt: ai-engine/README.md)
```

Frontend gọi qua gateway: `http://localhost:8080/api/v1`.
