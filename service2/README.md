# service2 – Hướng dẫn cho lập trình viên

Tài liệu này dành cho người được giao làm service2: đã biết Spring Boot nhưng chưa quen codebase này.
service2 (cổng 8082, Eureka `SERVICE2`) chạy Module 2 trên MongoDB `weather_db`: xác định vị trí, tìm kiếm & lịch sử
(UC2.1–2.2, `/api/v1/locations/**`), dự báo giờ / ngày và đối chiếu hôm qua (UC2.3–2.5, `/api/v1/forecast/**`), job quan trắc,
lưu trữ dự báo cho huấn luyện AI và job đồng bộ nội bộ (`/internal/jobs`). Hiện trạng khung: [mục 2.1](#21-hiện-trạng).

> Module Dự báo: thông số Open-Meteo, đơn vị, API, lịch job và hạn mức ở
> [mục 13](#13-module-dự-báo-m2-đã-triển-khai-thông-số-api-lịch--hạn-mức). Job nội bộ, `forecast_archive`, nhật ký thu thập,
> rate limit sau proxy và các tham số mới ở [mục 14](#14-job-nội-bộ-dữ-liệu-huấn-luyện-ai--nhật-ký-thu-thập).

Mọi quy ước dưới đây lấy từ code đang chạy của `service1`, `authen-service`, `hazelcast-service` và `commons`. Khi phân vân,
mở file tương ứng trong service1 và làm giống vậy. Quy ước chung của cả backend: [`../README.md`](../README.md).

Ký hiệu dùng trong tài liệu:
- **[ĐỀ XUẤT]**: gợi ý cách làm, team có thể đổi. Không phải hợp đồng API.
- **[TEAM QUYẾT]**: tài liệu chưa nói rõ hoặc mâu thuẫn, phải chốt trước khi làm.

Tài liệu liên quan: [`../README.md`](../README.md) (quy ước, biến môi trường, cách chạy),
[`../database/mongodb/README.md`](../database/mongodb/README.md) (collection, index, lưu ý Spring Data),
[`../hazelcast-service/README.md`](../hazelcast-service/README.md) (cache cụm), tài liệu mô tả DB / use case
`mo_ta_db_update.md` (nằm ngoài repo, xin từ nhóm).

**Mục lục**
1. [Mục tiêu & phạm vi](#1-mục-tiêu--phạm-vi)
2. [Hiện trạng khung & việc cần làm trước khi code](#2-hiện-trạng-khung--việc-cần-làm-trước-khi-code)
3. [Cấu trúc package bắt buộc](#3-cấu-trúc-package-bắt-buộc)
4. [Làm một API từ đầu đến cuối](#4-làm-một-api-từ-đầu-đến-cuối)
5. [Cấu hình & properties](#5-cấu-hình--properties)
6. [Bảo mật & người dùng](#6-bảo-mật--người-dùng)
7. [Database](#7-database)
8. [Cache, gọi service khác, job định kỳ](#8-cache-gọi-service-khác-job-định-kỳ)
9. [Đa ngôn ngữ](#9-đa-ngôn-ngữ)
10. [Test & chạy](#10-test--chạy)
11. [API mà FE đang chờ](#11-api-mà-fe-đang-chờ)
12. [Checklist trước khi tạo PR](#12-checklist-trước-khi-tạo-pr)
13. [Module Dự báo (M2) đã triển khai: thông số, API, lịch & hạn mức](#13-module-dự-báo-m2-đã-triển-khai-thông-số-api-lịch--hạn-mức)
14. [Job nội bộ, dữ liệu huấn luyện AI & nhật ký thu thập](#14-job-nội-bộ-dữ-liệu-huấn-luyện-ai--nhật-ký-thu-thập)

---

## 1. Mục tiêu & phạm vi

> Cập nhật 2026-10: Module 3 (mô phỏng) và Module 5 (dữ liệu & AI: ingestion, nguồn dữ liệu, model AI, xuất dữ liệu) do
> **simulation-service** đảm nhận; "Đồng bộ ngay" (UC5.5) gọi job nội bộ `/internal/jobs` của service1 / service2 (mục 14.1).
> Mục 1 giữ lại như ghi chép kế hoạch ban đầu.

### 1.1 Phần dự kiến giao cho service2 [ĐỀ XUẤT]

Đây là các khối mà frontend (`weather_forecast_frontend`) còn chạy bằng dữ liệu mock (`src/mocks/`), và collection của
chúng đã có sẵn trong `weather_db` nhưng chưa service nào dùng, trừ `raw_weather_ingestions` và `weather_data_sources`:
service1 ghi hai collection này sau mỗi lượt job Open-Meteo (`WeatherIngestionServiceImpl`: `rawRepository.insert(...)` và
`markSource()` → `updateSyncStatus(..., "ACTIVE" / "ERROR", ...)`; `GeoSeeder` còn `insertIfAbsent` nguồn `OPEN_METEO`).
Với hai collection đó, service2 chỉ đọc hoặc phải phối hợp với service1 (xem 4.2, 7.3).

| Module (tài liệu) | Use case | Trang FE (mock hiện tại) | Collection `weather_db` |
|---|---|---|---|
| M2 Dự báo | UC2.3 theo giờ, UC2.4 7–10 ngày, UC2.5 so với hôm qua | `/forecast` (`mocks/weatherData.js` → `getProvinceWeather`) | `hourly_forecasts`, `daily_forecasts`, `observed_weather_history` |
| M3 Mô phỏng what-if | UC3.1 chạy kịch bản, UC3.2 vùng khí tượng, UC3.3 xem kết quả theo giờ, UC3.4 lưu / tra cứu phiên, UC3.5 so với thực đo, UC3.6 vẽ vùng | `/simulation` (`AI_MODELS` + `getProvinceWeather`) | `simulation_scenarios`, `simulation_sessions`, `simulation_results`, `simulation_evaluations`, `meteorological_zones` |
| M5 Dữ liệu & AI | UC5.1–5.2 tra cứu dữ liệu thu thập, UC5.3 xuất Excel, UC5.4 phiên bản model AI, UC5.5 nguồn dữ liệu | `/data` (`mocks/systemData.js`: `buildIngestions`, `AI_MODELS`, `DATA_SOURCES`) | `raw_weather_ingestions` (chỉ đọc), `export_jobs`, `ai_model_versions`, `weather_data_sources` |

### 1.2 Chưa chốt nơi đặt [TEAM QUYẾT]

| Use case | Dữ liệu | Vì sao chưa rõ |
|---|---|---|
| UC6.4 tùy chọn cá nhân | `user_preferences` (`_id` = userId, nằm ở `weather_db`) | Nghiệp vụ "người dùng" nghiêng về authen-service, nhưng collection lại ở `weather_db`. FE đang lưu localStorage (`PreferencesContext`) |
| UC6.5 thông báo | `notification_settings`, `notification_events`, `user_notifications` | Sự kiện sinh ra từ dự báo (M2) và mô phỏng (M3), nên hợp với service2 |
| UC6.6 nhật ký | `audit_logs` | Hành động phát sinh ở mọi service (LOGIN ở authen-service, ROLE_CHANGE, SCENARIO_RUN...). Cần chốt cơ chế ghi |
| UC2.2 lịch sử tra cứu | `user_search_histories` | Tìm kiếm thuộc service1, nhưng service1 chưa ghi lịch sử |
| UC5.5 "Đồng bộ ngay" | `weather_data_sources` | Job Open-Meteo hiện tại nằm ở service1, nhưng service1 **chưa có API "sync now"**: controller chỉ có `/api/v1/map/**` (config, style, boundaries, weather) và `/api/v1/geo/**` (search, reverse, my-location); job chỉ chạy theo cron `app.weather.province-cron` / `grid-cron` và lượt lúc khởi động trong `WeatherScheduler`. Muốn có nút này cho `OPEN_METEO` thì phải thêm endpoint ở service1 (chủ của job) hoặc team chốt cơ chế khác; service2 hiện không có gì để gọi |

### 1.3 Không làm trong service2

| Chức năng | Đã có / nên ở | Ghi chú |
|---|---|---|
| Bản đồ, ranh giới, lớp thời tiết hiện tại, tìm kiếm, reverse geocode, "vị trí của tôi" (UC1.1–1.4, UC2.1) | service1: `/api/v1/map/**`, `/api/v1/geo/**` | Được đọc dữ liệu service1 ghi (mục 7.3), không viết lại |
| Job nạp thời tiết **hiện tại** từ Open-Meteo | service1 `scheduler/WeatherScheduler` | Ghi `region_weather_current`, `weather_grid_data`, `raw_weather_ingestions` |
| Đăng ký, đăng nhập, OTP, SSO, hồ sơ `/auth/me` (UC6.1, UC6.2) | authen-service | |
| Quản lý người dùng / vai trò (UC6.3, trang Admin → Người dùng) | khuyến nghị authen-service | Dữ liệu ở `weather_auth_db`. service2 **không** nối DB này |
| Quản trị cache | hazelcast-service `/api/v1/cache/**` | |
| Ma trận "Vai trò & Quyền" (`RolesTab`) | FE tĩnh | Không cần API |
| Chatbot (Module 4) | tạm hoãn | |

### 1.4 Câu hỏi cần chốt trước khi code [TEAM QUYẾT]

1. **Khách có xem Dự báo không?** Router FE cho khách vào `/forecast`, nhưng bảng Actor trong tài liệu ghi khách chỉ xem
   Module 1. Câu trả lời quyết định việc mở `public-paths` ở gateway (mục 2.6).
2. **Nguồn dự báo:** Open-Meteo (`sourceType: EXTERNAL_API`) hay model AI (`AI_MODEL`)? Repo chưa có model AI nào.
   Seed `03_seed_weather_db.js` khai báo nguồn `OPEN_METEO` với `config: { forecastDays: 10, pastDays: 1 }` và nguồn
   `OPEN_METEO_ARCHIVE`, nên hướng dự kiến có vẻ là Open-Meteo.
3. **Engine mô phỏng:** service2 tự tính tạm (rule-based) hay gọi một "AI Service" riêng? Chạy đồng bộ hay bất đồng bộ?
   DB có trạng thái `QUEUED` / `RUNNING`, FE có thanh tiến độ.
4. **UC6.4 / 6.5 / 6.6** đặt ở đâu (bảng 1.2).
5. **Đọc dữ liệu service1** bằng cách đọc thẳng `weather_db` hay gọi API service1 (mục 8.3)?
6. **Trường DB còn thiếu so với UI:** `tempMin` / `tempMax` / `precipitationProbability` cho ngày, `visibility`,
   `confidence`, loại dữ liệu của ingestion, `role` trong audit log. Thêm vào DB hay bỏ khỏi UI?
   (`aqi` chỉ có trong dữ liệu sinh ở `src/mocks/weatherData.js`, chưa component nào của FE hiển thị, nên không tính.)
7. **Xuất Excel:** giữ xuất CSV phía trình duyệt (FE đang làm) hay làm `export_jobs` (XLSX) ở backend?
8. `meteorological_zones` và `ai_model_versions` **chưa có seed**.

---

## 2. Hiện trạng khung & việc cần làm trước khi code

### 2.1 Hiện trạng

Khung đã chuyển xong sang MongoDB (không còn JPA / SQL Server / MapStruct); các mục 2.2–2.8 dưới đây giữ lại như ghi chép
các bước đã làm khi dựng khung, dùng để tham khảo khi tạo service mới.

| Phần | Hiện tại |
|---|---|
| `service2/pom.xml` | `<parent>` của pom gốc; `commons`, `security-common`, web, **data-mongodb**, validation, security, actuator, Hazelcast client, JTS, Resilience4j (rate limiter, circuit breaker), eureka-client, config. Lombok + `spring-boot-starter-test` lấy từ pom gốc. Không còn data-jpa, mssql-jdbc, mapstruct |
| `Service2Application` | `scanBasePackages = {"com.weather.service2", "com.weather.commons"}`, `@ConfigurationPropertiesScan`, `@EnableDiscoveryClient`, `@EnableScheduling` |
| `src/main/resources/application.yml` | Cổng 8082, `optional:configserver:${CONFIG_SERVER_URL}`, Mongo `${WEATHER_MONGODB_URI:mongodb://localhost:27017/weather_db}` (`auto-index-creation: false`), `jwt.*`, toàn bộ `app.*` (mặc định = `config/AppProperties`) |
| `config-service/.../config/service2/application.yml` | Cùng khóa / cùng biến môi trường với bản cục bộ (không có `spring.datasource` / `jpa`) |
| Dữ liệu | `weather_db` (MongoDB): đọc `administrative_boundaries`, `user_preferences`; ghi `hourly_forecasts`, `daily_forecasts`, `forecast_archive`, `observed_weather_history`, `user_search_histories`, `raw_weather_ingestions`, `job_locks`, trạng thái nguồn `OPEN_METEO_ARCHIVE` trong `weather_data_sources`. Index: `config/MongoIndexInitializer` (khớp `database/mongodb/02_init_weather_db.js`) |
| Bảo mật | security-common (`JwtAuthenticationFilter`): `/api/v1/locations/recent` cần đăng nhập, `/internal/jobs/**` chỉ ADMIN, còn lại public (token tùy chọn) |

service2 có trong `<modules>` của pom gốc: build lỗi ở service2 làm hỏng build cả dự án. Build / test riêng module:
`mvn -q -B clean test -pl service2` (luôn kèm `clean`).

### 2.2 `service2/pom.xml`

Bỏ data-jpa, mssql-jdbc, mapstruct, mapstruct-processor và Lombok viết cứng. **Giữ nguyên** `<parent>`
(`com.weather:weather-forecast-backend:1.0.0`) và `<modelVersion>4.0.0</modelVersion>` của pom hiện tại (giống
`service1/pom.xml`), chỉ thay phần `<dependencies>` và `<build>` theo bản dưới đây. Mất `<parent>` là mất BOM Spring Boot /
Spring Cloud của pom gốc: các dependency không khai version (web, data-mongodb, eureka...) và `${lombok.version}` không
resolve được, build hỏng.

```xml
<parent>
    <artifactId>weather-forecast-backend</artifactId>
    <groupId>com.weather</groupId>
    <version>1.0.0</version>
</parent>
<modelVersion>4.0.0</modelVersion>

<artifactId>service2</artifactId>

<dependencies>
    <dependency>
        <groupId>com.weather</groupId>
        <artifactId>commons</artifactId>
        <version>1.0.0</version>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-data-mongodb</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-validation</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-actuator</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.cloud</groupId>
        <artifactId>spring-cloud-starter-netflix-eureka-client</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.cloud</groupId>
        <artifactId>spring-cloud-starter-config</artifactId>
    </dependency>
</dependencies>

<build>
    <plugins>
        <plugin>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-maven-plugin</artifactId>
            <configuration>
                <excludes>
                    <exclude>
                        <groupId>org.projectlombok</groupId>
                        <artifactId>lombok</artifactId>
                    </exclude>
                </excludes>
            </configuration>
        </plugin>
        <plugin>
            <groupId>org.apache.maven.plugins</groupId>
            <artifactId>maven-compiler-plugin</artifactId>
            <configuration>
                <source>17</source>
                <target>17</target>
                <parameters>true</parameters>
                <annotationProcessorPaths>
                    <path>
                        <groupId>org.projectlombok</groupId>
                        <artifactId>lombok</artifactId>
                        <version>${lombok.version}</version>
                    </path>
                </annotationProcessorPaths>
            </configuration>
        </plugin>
    </plugins>
</build>
```

- Lombok (optional) và `spring-boot-starter-test` đã được pom gốc thêm cho mọi module, không cần khai lại.
- Thêm khi cần: Hazelcast (mục 8.1), Resilience4j cho nguồn ngoài có rate limit (mục 8.2), `security-common` (chỉ khi
  chọn cách B ở mục 6.3).
- Sau khi đổi dependency, chạy `mvn clean` để xóa jar cũ trong `target/`.

### 2.3 `Service2Application.java`

```java
package com.weather.service2;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * service2: dự báo, mô phỏng what-if, dữ liệu & AI.
 */
@SpringBootApplication(scanBasePackages = {"com.weather.service2", "com.weather.commons"})
@ConfigurationPropertiesScan
@EnableDiscoveryClient
// @EnableScheduling   // chỉ thêm khi có job @Scheduled (mục 8.4)
public class Service2Application {
    public static void main(String[] args) {
        SpringApplication.run(Service2Application.class, args);
    }
}
```

`commons` là thư viện thường, không phải auto-configuration. Thiếu `"com.weather.commons"` trong `scanBasePackages` thì
lỗi trả về không có dạng `ApiResponse` và không dịch được message.

### 2.4 `service2/src/main/resources/application.yml` (bản cục bộ)

Bản này phải đủ để service2 chạy **không cần** config-service (giống service1):

```yaml
# Cấu hình mặc định của service2. Config server (nếu chạy) ghi đè các giá trị này;
# bản trên config-service (config-service/src/main/resources/config/service2/application.yml) phải dùng cùng biến môi trường.
# Tham số app.* còn lại và giá trị mặc định: config/AppProperties.java.
# Chạy độc lập: --spring.cloud.config.enabled=false --eureka.client.enabled=false
# Đổi cổng: --server.port=<cổng> (không đặt SERVER_PORT trong .env dùng chung vì Spring Boot áp cho mọi service).
server:
  port: 8082

spring:
  application:
    name: service2
  config:
    import: "optional:configserver:${CONFIG_SERVER_URL:http://localhost:8888}"
  data:
    mongodb:
      uri: ${WEATHER_MONGODB_URI:mongodb://localhost:27017/weather_db}
      auto-index-creation: false

eureka:
  client:
    service-url:
      defaultZone: ${EUREKA_URL:http://localhost:8761/eureka/}
  instance:
    prefer-ip-address: true

management:
  endpoints:
    web:
      exposure:
        include: health,info

logging:
  level:
    org.mongodb.driver: WARN

# app:   # tham số của service2 (mục 5), kebab-case, giá trị mặc định = giá trị trong config/AppProperties
```

### 2.5 `config-service/src/main/resources/config/service2/application.yml` (bản config-service phát)

Viết lại toàn bộ file:
- **Xóa** `spring.datasource.*` và `spring.jpa.*`.
- Đổi Eureka sang `${EUREKA_URL:http://localhost:8761/eureka/}` và thêm `prefer-ip-address: true`.
- Thêm `spring.data.mongodb.*`, `management.*` và các khóa `app.*`.
- `jwt.secret`: **xóa** nếu dùng cách A ở mục 6.3 (khuyến nghị, không có gì đọc khóa này). Nếu dùng cách B thì giữ
  `${JWT_SECRET:WEATHER_FORECAST_SECRET_KEY_CHANGE_ME_2026_AT_LEAST_32_BYTES}` (giống authen-service và api-gateway) và
  thêm cùng khóa vào bản cục bộ.

```yaml
# Cấu hình service2 do config-service phát. Giá trị mặc định đầy đủ nằm trong
# service2/src/main/resources/application.yml (service chạy được cả khi không có config server) và
# service2/.../config/AppProperties.java. Khóa có ở cả hai file phải cùng giá trị / cùng biến môi trường.
server:
  port: 8082

spring:
  application:
    name: service2
  data:
    mongodb:
      uri: ${WEATHER_MONGODB_URI:mongodb://localhost:27017/weather_db}
      auto-index-creation: false

eureka:
  client:
    service-url:
      defaultZone: ${EUREKA_URL:http://localhost:8761/eureka/}
  instance:
    prefer-ip-address: true

management:
  endpoints:
    web:
      exposure:
        include: health,info
```

Bản config-service **không** có `spring.config.import`. config-service chạy chế độ `native`, đọc
`classpath:/config/{application}`: file nằm trong jar, nên sửa xong phải **build lại và khởi động lại config-service**.

### 2.6 Route ở api-gateway

Route chỉ khai ở **một** chỗ: `config-service/src/main/resources/config/api-gateway/application.yml`, khóa
`spring.cloud.gateway.routes`. File `api-gateway/src/main/resources/application.yml` chỉ có tên + import config, không có route.

Hiện có sẵn route `id: service2` → `lb://SERVICE2`, `Path=/api/v1/service2/**`. Gateway **không** có `StripPrefix`:
đường dẫn chuyển nguyên tới service, nên `@RequestMapping` trong controller phải chứa cả `/api/v1/...`.

**[ĐỀ XUẤT]** Đặt route theo nhóm nghiệp vụ, giống service1 (`service1-map` → `/api/v1/map/**`,
`service1-geo` → `/api/v1/geo/**`). Thêm các khối sau vào danh sách `routes`, ngay trước khối `- id: service2` hiện có:

```yaml
        # service2: dự báo, mô phỏng, dữ liệu & AI, thông báo
        - id: service2-forecast
          uri: lb://SERVICE2
          predicates:
            - Path=/api/v1/forecast/**
        - id: service2-simulation
          uri: lb://SERVICE2
          predicates:
            - Path=/api/v1/simulation/**
        - id: service2-data
          uri: lb://SERVICE2
          predicates:
            - Path=/api/v1/data/**
        - id: service2-notifications        # chỉ khi team giao UC6.5 cho service2
          uri: lb://SERVICE2
          predicates:
            - Path=/api/v1/notifications/**
```

- Route `service2` cũ (`/api/v1/service2/**`) giữ hay xóa đều được: FE không dùng. `JwtAuthGlobalFilterTest` dùng chuỗi
  `/api/v1/service2/data` làm ví dụ nhưng tự dựng cấu hình, không đọc file yml này.
- Tiền tố mới không được trùng route đã có: `/api/v1/map`, `/geo`, `/service1`, `/auth`, `/cache`.
- Đường dẫn công khai (khách gọi được): thêm vào `gateway.security.public-paths` trong cùng file, vd. `- /api/v1/forecast/**`
  nếu team chốt khách xem được Dự báo (câu hỏi 1.4.1). Mẫu `/api/v1/*/public/**` đã mở sẵn, nên mọi
  `/api/v1/<nhóm>/public/**` đều công khai.
- Response header mới mà FE cần đọc (vd. `Content-Disposition` khi tải file xuất) phải thêm vào
  `globalcors...exposed-headers` (hiện có `[X-Session-Id, ETag]`).
- Sửa xong: build lại + khởi động lại config-service, rồi **khởi động lại api-gateway** (gateway không có endpoint refresh).

### 2.7 Eureka & cổng

- Có `spring-cloud-starter-netflix-eureka-client` + `@EnableDiscoveryClient` + `spring.application.name: service2`, service
  tự đăng ký vào service-registry (8761) với tên **SERVICE2**. Tên này khớp `uri: lb://SERVICE2` ở gateway.
- Cổng 8082 khai ở **cả hai** bản yml. Không dùng biến `SERVER_PORT` (Spring Boot áp nó cho mọi service). Muốn đổi cổng
  khi chạy: `--server.port=<cổng>`.

### 2.8 Thứ tự việc cần làm

1. Tạo nhánh `feature/service2-<chức-năng>` từ `main`.
2. Sửa `pom.xml`, `Service2Application`, hai bản yml (mục 2.2–2.5). Chạy `mvn -pl service2 -am clean install`: service2
   phải khởi động được, `GET http://localhost:8082/actuator/health` trả `UP`.
3. Thêm route gateway (mục 2.6).
4. Thêm `config/MongoConfig` và `config/MongoIndexInitializer` (mục 7), `test/.../support/AbstractIntegrationTest` (mục 10).
5. Làm API đầu tiên theo mục 4.

---

## 3. Cấu trúc package bắt buộc

Chỉ tạo package khi có class thuộc lớp đó. Cây dưới đây là đích dự kiến; tên class là ví dụ **[ĐỀ XUẤT]**.

```
service2/src/main/java/com/weather/service2/
├── Service2Application.java
├── controller/      ForecastController, SimulationController, DataSourceController, AiModelController, IngestionController
├── service/         CHỈ interface: ForecastService, SimulationService, DataSourceService, ... (Javadoc nghiệp vụ trên method)
│   └── impl/        ForecastServiceImpl implements ForecastService (@Service), ...
├── dto/
│   ├── request/     CreateScenarioRequest, UpdateDataSourceStatusRequest, ... (record + Bean Validation)
│   └── response/    ForecastResponse, DataSourceResponse, ... (record, kiểu con chỉ dùng trong một response là record lồng)
├── repository/      HourlyForecastRepository, SimulationScenarioRepository, ... (+ *RepositoryCustom / *RepositoryCustomImpl)
│   └── support/     helper chung cho CustomImpl (vd. chép BulkWriteSupport / BulkResult của service1)
├── model/           HourlyForecast, DailyForecast, SimulationScenario, SimulationSession, AiModelVersion, WeatherDataSource,
│                    JobLock, WeatherMetrics (METRICS nhúng)
├── mapper/          HourlyForecastMapper, SimulationScenarioMapper, WeatherDataSourceMapper, ... (@Component thuần)
├── client/          OpenMeteoForecastClient, ... (mọi lời gọi HTTP ra ngoài)
├── scheduler/       ForecastScheduler, JobLockManager
├── cache/           truy cập Hazelcast + bộ nhớ (chép GeoCache của service1)
├── component/       bean hỗ trợ dùng chung trong service
├── security/        RoleGuard (kiểm vai trò theo X-User-Roles, mục 6)
├── util/            TimeUtils, ... (*Utils: final, constructor private, chỉ method tĩnh)
├── constant/        ApiPaths, MongoCollections, CacheNames, UserHeaders, Roles, ForecastJobs
├── exception/       exception riêng (nếu cần); lỗi chung dùng AppException + GlobalExceptionHandler của commons
└── config/          AppProperties, MongoConfig, MongoIndexInitializer, HttpClientConfig, HazelcastClientConfig, ...
src/main/resources/
├── application.yml
├── i18n/messages.properties        tiếng Việt (mặc định), UTF-8
├── i18n/messages_en.properties     tiếng Anh, cùng khóa
└── hazelcast-client.yaml           chỉ khi dùng Hazelcast (mục 8.1)
```

| Package | Hậu tố / dạng | Quy tắc |
|---|---|---|
| `controller/` | `*Controller` (`@RestController`, `@RequestMapping(ApiPaths.X)`, `@RequiredArgsConstructor`) | Nhận + validate input, kiểm quyền, gọi service (interface), bọc `ApiResponse`. Không chứa nghiệp vụ |
| `service/` | interface `*Service` | Chỉ interface. Javadoc nêu nghiệp vụ và lỗi nào trả khóa nào |
| `service/impl/` | `XxxServiceImpl implements XxxService` (`@Service`) | Nơi xử lý nghiệp vụ. Bean khác chỉ inject interface, không inject `...Impl` |
| `repository/` | `*Repository extends MongoRepository<Model, Id>`, fragment `*RepositoryCustom` + `*RepositoryCustomImpl` | Một repository cho mỗi collection. `MongoTemplate` chỉ dùng ở đây và `config/` |
| `model/` | danh từ số ít theo collection, không hậu tố | `@Document(collection = MongoCollections.X)`, không `@Indexed` |
| `mapper/` | `*Mapper` (`@Component`) | **Mọi** chuyển đổi model → response và request → model. Không inject repository, không I/O |
| `client/` | `*Client` (`@Component`) | Mỗi API bên ngoài một client. Service không gọi HTTP trực tiếp |
| `dto/request/` | `*Request` (record) | `message = "{khoa.i18n}"` trên annotation validation |
| `dto/response/` | `*Response` (record) | Kiểu dùng chung cho nhiều response để top-level, cũng có hậu tố `Response` |
| `util/` | `*Utils` | final class, constructor private, method tĩnh |
| `constant/` | tên mô tả nhóm hằng | final class, constructor private. Tên collection, map cache, header, đường dẫn API chỉ khai **một** lần ở đây |
| `config/` | `*Config` (`@Configuration`), `*Properties` (`@ConfigurationProperties`) | Tham số tinh chỉnh nằm dưới `app.*` |
| `exception/` | `*Exception`, `*ExceptionHandler` | Exception nội bộ không đi ra client; nếu có thể tới client thì đổi sang `AppException(messageKey)` |

Code style trong dự án: DI qua constructor bằng `@RequiredArgsConstructor` (viết constructor tay khi cần `@Qualifier` hoặc
lấy nhánh `props.getX()`), `@Slf4j`, model dùng `@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor`,
`*Properties` dùng `@Data`. Javadoc / comment / log viết tiếng Việt (log không phải message trả client).

---

## 4. Làm một API từ đầu đến cuối

Ví dụ **[ĐỀ XUẤT]** cho UC5.5 (tab "Nguồn dữ liệu" trên trang `/data`), trên collection `weather_data_sources` đã có sẵn
3 nguồn từ seed (`OPEN_METEO`, `OPEN_METEO_ARCHIVE`, `RAINVIEWER`):
- `GET /api/v1/data/sources` – RESEARCHER, ADMIN xem danh sách.
- `PATCH /api/v1/data/sources/{code}` body `{ "status": "INACTIVE" }` – chỉ ADMIN.

Luồng: `constant/ApiPaths` → `controller/DataSourceController` → `service/DataSourceService` →
`service/impl/DataSourceServiceImpl` → `repository/WeatherDataSourceRepository` (+ Custom) → `model/WeatherDataSource` →
`mapper/WeatherDataSourceMapper` → `dto/response/DataSourceResponse`, bọc trong `ApiResponse`.
Mẫu gốc trong service1: `GET /api/v1/map/boundaries/{code}` (`BoundaryController` → `BoundaryServiceImpl` →
`AdministrativeBoundaryRepository` → `AdministrativeBoundaryMapper`).

### 4.1 Hằng số: `constant/`

```java
package com.weather.service2.constant;

/** Đường dẫn API của service2 (gateway không StripPrefix nên phải gồm cả /api/v1). */
public final class ApiPaths {

    public static final String FORECAST = "/api/v1/forecast";
    public static final String SIMULATION = "/api/v1/simulation";
    public static final String DATA = "/api/v1/data";
    public static final String DATA_SOURCES = DATA + "/sources";

    private ApiPaths() {
    }
}
```

```java
package com.weather.service2.constant;

/** Tên các collection MongoDB mà service2 đọc / ghi (theo database/mongodb/02_init_weather_db.js). */
public final class MongoCollections {

    public static final String WEATHER_DATA_SOURCES = "weather_data_sources";

    private MongoCollections() {
    }
}
```

`UserHeaders` và `Roles` dùng cho kiểm quyền: xem mục 6.2.

### 4.2 Model: `model/WeatherDataSource.java`

```java
package com.weather.service2.model;

import com.weather.service2.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;
import java.util.Map;

/** Nguồn dữ liệu thời tiết (collection weather_data_sources), _id = mã nguồn (^[A-Z0-9_]+$). */
@Document(collection = MongoCollections.WEATHER_DATA_SOURCES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeatherDataSource {

    @MongoId(FieldType.STRING)
    private String id;

    private String name;

    /** EXTERNAL_API | SENSOR | SATELLITE | RADAR | MANUAL. */
    private String type;

    /** REST | FTP | FILE_UPLOAD | STREAM | MANUAL. */
    private String connectionMethod;

    private String endpointUrl;

    private String coverageArea;

    private Map<String, Object> config;

    /** ACTIVE | INACTIVE | ERROR. */
    private String status;

    private Instant lastSyncAt;

    private Instant createdAt;

    private Instant updatedAt;
}
```

- Tên collection lấy từ hằng, không viết chuỗi trong `@Document`. Không `@Indexed` (index tạo ở mục 7.4).
- `_id` là mã tự nhiên dạng chuỗi → `@MongoId(FieldType.STRING)`. Với `@Id String`, Spring tự đổi chuỗi hex 24 ký tự
  thành `ObjectId`.
- Thời gian dùng `Instant` (lưu `date` UTC). Tọa độ GeoJSON theo thứ tự `[kinh độ, vĩ độ]`.
- service1 cũng có model cho collection này và **ghi lại `status` / `lastSyncAt` của `OPEN_METEO` sau mỗi lượt job**
  (`WeatherDataSourceRepositoryCustomImpl.updateSyncStatus`). Đổi status của nguồn này từ service2 sẽ bị lượt job sau
  ghi đè; team cần chốt ý nghĩa của `INACTIVE` với service1.

### 4.3 Repository: `repository/`

Truy vấn đơn giản khai trên interface. Không cần cả document thì luôn dùng projection (`fields`):

```java
package com.weather.service2.repository;

import com.weather.service2.model.WeatherDataSource;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.List;
import java.util.Optional;

/** Truy cập weather_data_sources. Danh sách / chi tiết không nạp config (cấu hình riêng của nguồn). */
public interface WeatherDataSourceRepository extends MongoRepository<WeatherDataSource, String>,
        WeatherDataSourceRepositoryCustom {

    @Query(value = "{}", fields = "{ 'config': 0 }", sort = "{ '_id': 1 }")
    List<WeatherDataSource> findSummaries();

    @Query(value = "{ '_id': ?0 }", fields = "{ 'config': 0 }")
    Optional<WeatherDataSource> findSummaryById(String code);
}
```

Ghi từng trường (`$set`) đặt ở fragment Custom. Spring Data tự nhận `*Impl` theo tên: **không** gắn `@Component`,
nhận `MongoTemplate` qua constructor:

```java
package com.weather.service2.repository;

import java.time.Instant;

public interface WeatherDataSourceRepositoryCustom {

    /** $set status, updatedAt. Trả false nếu không có nguồn {@code code}. */
    boolean updateStatus(String code, String status, Instant now);
}
```

```java
package com.weather.service2.repository;

import com.weather.service2.model.WeatherDataSource;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class WeatherDataSourceRepositoryCustomImpl implements WeatherDataSourceRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public boolean updateStatus(String code, String status, Instant now) {
        Update update = new Update().set("status", status).set("updatedAt", now);
        return mongoTemplate.updateFirst(query(where("_id").is(code)), update, WeatherDataSource.class)
                .getMatchedCount() > 0;
    }
}
```

Quy tắc ghi (README gốc, mục "Truy cập MongoDB"):
- `insert` khi cần phát hiện trùng (unique index → `DuplicateKeyException`). Đổi lỗi này thành `AppException.conflict(...)`
  theo tên index, xem `authen-service/.../util/MongoErrorUtils.java`.
- Cập nhật / upsert từng trường bằng `$set` / `$setOnInsert` / `$inc` trong Custom (mẫu:
  `service1/.../repository/UserLocationContextRepositoryCustomImpl.java`).
- **Không** dùng `save()` / `saveAll()` thay cho hai cách trên (ghi đè cả document, mất thay đổi đồng thời).
- Ghi hàng loạt (vd. 72 giờ × 34 tỉnh kết quả mô phỏng) là **một** `bulkOps`, không ghi từng document trong vòng lặp.
  Mẫu: `service1/.../repository/AdministrativeBoundaryRepositoryCustomImpl.upsertProvinces` + `repository/support/BulkWriteSupport`.
- Kiểu kết quả không phải document (projection, dòng aggregation) để lồng trong repository trả về nó (vd.
  `WeatherGridDataRepository.LatestPerGrid`).

### 4.4 DTO: `dto/request/`, `dto/response/`

```java
package com.weather.service2.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record UpdateDataSourceStatusRequest(
        @NotBlank(message = "{data.source.status.required}")
        @Pattern(regexp = "ACTIVE|INACTIVE|ERROR", message = "{data.source.status.invalid}")
        String status) {
}
```

```java
package com.weather.service2.dto.response;

/** Một nguồn dữ liệu. lastSyncAt: ISO-8601 (giờ Việt Nam), null nếu chưa đồng bộ lần nào. */
public record DataSourceResponse(String code, String name, String type, String connectionMethod,
                                 String coverageArea, String status, String lastSyncAt) {
}
```

Thời gian trong response của service1 là chuỗi ISO-8601 offset `+07:00`, tạo bằng `service1/.../util/TimeUtils.iso(Instant)`.
Muốn giống vậy thì chép `TimeUtils` sang `com.weather.service2.util` (hoặc đề xuất chuyển vào `commons`).

### 4.5 Mapper: `mapper/WeatherDataSourceMapper.java`

```java
package com.weather.service2.mapper;

import com.weather.service2.dto.response.DataSourceResponse;
import com.weather.service2.model.WeatherDataSource;
import com.weather.service2.util.TimeUtils;
import org.springframework.stereotype.Component;

/** weather_data_sources -> DTO. Không đọc DB: phía gọi truyền sẵn dữ liệu. */
@Component
public class WeatherDataSourceMapper {

    public DataSourceResponse toResponse(WeatherDataSource s) {
        return new DataSourceResponse(s.getId(), s.getName(), s.getType(), s.getConnectionMethod(),
                s.getCoverageArea(), s.getStatus(), TimeUtils.iso(s.getLastSyncAt()));
    }
}
```

Impl không tự `new XxxResponse(...)` từ model. Cần thêm dữ liệu (vd. tên tỉnh từ mã) thì service nạp trước rồi truyền vào
mapper qua tham số.

### 4.6 Service: interface + impl

```java
package com.weather.service2.service;

import com.weather.service2.dto.request.UpdateDataSourceStatusRequest;
import com.weather.service2.dto.response.DataSourceResponse;

import java.util.List;

/** Nguồn dữ liệu thời tiết (weather_data_sources) – UC5.5. */
public interface DataSourceService {

    /** Mọi nguồn, sắp theo mã, không kèm config. */
    List<DataSourceResponse> list();

    /** Đổi trạng thái một nguồn. Không có nguồn -> 404 data.source.notFound. */
    DataSourceResponse updateStatus(String code, UpdateDataSourceStatusRequest request);
}
```

```java
package com.weather.service2.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service2.dto.request.UpdateDataSourceStatusRequest;
import com.weather.service2.dto.response.DataSourceResponse;
import com.weather.service2.mapper.WeatherDataSourceMapper;
import com.weather.service2.repository.WeatherDataSourceRepository;
import com.weather.service2.service.DataSourceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DataSourceServiceImpl implements DataSourceService {

    private final WeatherDataSourceRepository sourceRepository;
    private final WeatherDataSourceMapper sourceMapper;

    @Override
    public List<DataSourceResponse> list() {
        return sourceRepository.findSummaries().stream().map(sourceMapper::toResponse).toList();
    }

    @Override
    public DataSourceResponse updateStatus(String code, UpdateDataSourceStatusRequest request) {
        if (!sourceRepository.updateStatus(code, request.status(), Instant.now())) {
            throw AppException.notFound("data.source.notFound", code);
        }
        return sourceRepository.findSummaryById(code).map(sourceMapper::toResponse)
                .orElseThrow(() -> AppException.notFound("data.source.notFound", code));
    }
}
```

`AppException` (commons) có các factory `badRequest` (400), `unauthorized` (401, mọi lỗi xác thực / phân quyền kể cả thiếu quyền), `tokenExpired` (403, CHỈ cho token hết hạn), `notFound` (404),
`conflict` (409), `tooManyRequests` (429), `serviceUnavailable` (503). Tham số sau khóa điền vào `{0}`, `{1}`... của message.

### 4.7 Controller: `controller/DataSourceController.java`

```java
package com.weather.service2.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.commons.i18n.Messages;
import com.weather.service2.constant.ApiPaths;
import com.weather.service2.constant.Roles;
import com.weather.service2.constant.UserHeaders;
import com.weather.service2.dto.request.UpdateDataSourceStatusRequest;
import com.weather.service2.dto.response.DataSourceResponse;
import com.weather.service2.security.RoleGuard;
import com.weather.service2.service.DataSourceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Nguồn dữ liệu (UC5.5): RESEARCHER / ADMIN xem, ADMIN đổi trạng thái. */
@RestController
@RequestMapping(ApiPaths.DATA_SOURCES)
@RequiredArgsConstructor
public class DataSourceController {

    private final DataSourceService dataSourceService;   // interface, không inject ...Impl
    private final Messages messages;

    @GetMapping
    public ApiResponse<List<DataSourceResponse>> list(
            @RequestHeader(value = UserHeaders.USER_ROLES, required = false) String roles) {
        RoleGuard.requireAny(roles, Roles.RESEARCHER, Roles.ADMIN);
        return ApiResponse.ok(dataSourceService.list());
    }

    @PatchMapping("/{code}")
    public ApiResponse<DataSourceResponse> updateStatus(@PathVariable String code,
                                                        @Valid @RequestBody UpdateDataSourceStatusRequest request,
                                                        @RequestHeader(value = UserHeaders.USER_ROLES, required = false) String roles) {
        RoleGuard.requireAny(roles, Roles.ADMIN);
        return ApiResponse.ok("data.source.updated", messages.get("data.source.updated"),
                dataSourceService.updateStatus(code, request));
    }
}
```

- Đọc dữ liệu: `ApiResponse.ok(data)` (`success: true`, `message: "OK"`, không có `code`).
- Thao tác có thông báo cho người dùng: `ApiResponse.ok(code, messages.get(code), data)`. authen-service gom thành helper
  `private <T> ApiResponse<T> ok(String code, T data)` trong `AuthController`.
- Endpoint trả dữ liệu thô (file, GeoJSON) dùng `ResponseEntity<byte[]>` (mẫu `BoundaryController.provinces()`).

### 4.8 Message i18n

`src/main/resources/i18n/messages.properties` (tiếng Việt, mặc định, UTF-8):

```properties
# Message riêng của service2 (ngôn ngữ mặc định: tiếng Việt). Bản dịch: messages_en.properties.
# Dữ liệu (tên tỉnh, tên kịch bản...) không nằm ở đây.

# --- Dữ liệu & AI: nguồn dữ liệu ---
data.source.notFound=Không tìm thấy nguồn dữ liệu {0}
data.source.updated=Đã cập nhật nguồn dữ liệu
data.source.status.required=Thiếu trạng thái (status)
data.source.status.invalid=status chỉ nhận ACTIVE, INACTIVE hoặc ERROR
```

`src/main/resources/i18n/messages_en.properties` (cùng khóa):

```properties
data.source.notFound=Data source {0} not found
data.source.updated=Data source updated
data.source.status.required=Status is required
data.source.status.invalid=status must be ACTIVE, INACTIVE or ERROR
```

Lỗi thiếu quyền (401) dùng khóa chung `error.forbidden` có sẵn trong `commons/src/main/resources/i18n/common*.properties`.

### 4.9 Kết quả trả về

```json
{ "success": true, "message": "OK", "data": [
    { "code": "OPEN_METEO", "name": "Open-Meteo Forecast API", "type": "EXTERNAL_API", "connectionMethod": "REST",
      "coverageArea": "Toàn cầu", "status": "ACTIVE", "lastSyncAt": "2026-10-01T10:15:00+07:00" } ],
  "timestamp": "2026-10-01T03:15:02.123Z" }
```

Lỗi (do `GlobalExceptionHandler` của commons dựng, `message` dịch theo `Accept-Language`):

```json
{ "success": false, "code": "data.source.notFound", "message": "Data source ABC not found", "timestamp": "..." }
```

Lỗi validation body: HTTP 400, `code: "error.validation"`, kèm `"errors": { "status": "<message đã dịch>" }`.
(Ví dụ JSON chỉ minh họa hình dạng; giá trị `coverageArea`, `lastSyncAt` tùy dữ liệu.)

### 4.10 Test

```java
package com.weather.service2;

import com.weather.service2.model.WeatherDataSource;
import com.weather.service2.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DataSourceApiTest extends AbstractIntegrationTest {

    @BeforeEach
    void seed() {
        mongo.dropCollection(WeatherDataSource.class);
        mongo.insert(WeatherDataSource.builder().id("OPEN_METEO").name("Open-Meteo Forecast API")
                .type("EXTERNAL_API").connectionMethod("REST").status("ACTIVE").build());
    }

    @Test
    void listNeedsResearcherOrAdmin() throws Exception {
        mvc.perform(get("/api/v1/data/sources").header("X-User-Roles", "USER,RESEARCHER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].code").value("OPEN_METEO"));
        mvc.perform(get("/api/v1/data/sources").header("X-User-Roles", "USER"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("error.forbidden"));
    }

    @Test
    void updateStatus() throws Exception {
        mvc.perform(patch("/api/v1/data/sources/OPEN_METEO").header("X-User-Roles", "ADMIN")
                        .header("Accept-Language", "en")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("data.source.updated"))
                .andExpect(jsonPath("$.message").value("Data source updated"))
                .andExpect(jsonPath("$.data.status").value("INACTIVE"));
        mvc.perform(patch("/api/v1/data/sources/NOPE").header("X-User-Roles", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
    }
}
```

Lớp nền `AbstractIntegrationTest`: mục 10.1.

### 4.11 Sau khi API chạy

- Route gateway cho `/api/v1/data/**` đã có chưa (mục 2.6)?
- FE: tạo `src/services/dataApi.js` theo mẫu `mapApi.js` (hàm trả `res.data?.data`), thay mock `DATA_SOURCES` trong `SourcesTab`.

---

## 5. Cấu hình & properties

### 5.1 `config/AppProperties`

Mọi tham số tinh chỉnh (URL nguồn ngoài, timeout, TTL, giới hạn, ngưỡng, cron) nằm trong **một** class `*Properties`,
prefix `app`, có giá trị mặc định bằng giá trị đang dùng và có Javadoc. Ví dụ **[ĐỀ XUẤT]** (tên khóa và giá trị chỉ minh họa):

```java
package com.weather.service2.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** Cấu hình "app.*" của service2. Giá trị mặc định dùng được khi không có config server. */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Forecast forecast = new Forecast();

    @Data
    public static class Forecast {
        /** Số giờ mặc định của /forecast/{regionCode}/hourly (FE hiển thị 24 giờ). */
        private int defaultHours = 24;
        /** Số ngày tối đa của /daily (FE có tab 7 và 10 ngày). */
        private int maxDays = 10;
        /** Bật / tắt job nạp dự báo. */
        private boolean schedulerEnabled = true;
        private String cron = "0 0 * * * *";
        /** Độ dài một lượt của khóa job_locks: PHẢI bằng chu kỳ của cron. */
        private Duration slot = Duration.ofHours(1);
        private String timezone = "Asia/Ho_Chi_Minh";
    }
}
```

- Đăng ký nhờ `@ConfigurationPropertiesScan` trên Application, không cần `@Component`.
- Dùng: inject `AppProperties props` rồi lấy nhánh trong constructor (`this.props = props.getForecast();`), như
  `OpenMeteoClient` và `WeatherScheduler` của service1.
- Thời lượng dùng `Duration`; trong yml viết `10s`, `15m`, `24h`, `7d`.
- Trong `@Scheduled` lấy từ property kèm mặc định trùng `AppProperties`:
  `@Scheduled(cron = "${app.forecast.cron:0 0 * * * *}", zone = "${app.forecast.timezone:Asia/Ho_Chi_Minh}")`.

### 5.2 Không hardcode

- Tên collection, tên map cache, tên header, đường dẫn API, tên job, múi giờ: khai **một** hằng trong `constant/`.
- Message trả client: khóa i18n (mục 9). Không viết chuỗi trả client trong code.
- URL hạ tầng và secret: biến môi trường có mặc định dev.

### 5.3 Hai bản yml

| File | Vai trò |
|---|---|
| `service2/src/main/resources/application.yml` | Mặc định khi chạy **không** có config-service; có `spring.config.import` |
| `config-service/src/main/resources/config/service2/application.yml` | Bản config-service phát, **ghi đè** bản trên khi chạy đủ hệ thống; không có `spring.config.import` |

Khóa có ở cả hai bản phải **cùng giá trị / cùng biến môi trường**. Thêm khóa `app.*` có biến môi trường thì thêm vào cả hai.
Sửa bản config-service thì build lại + khởi động lại config-service.

### 5.4 Biến môi trường

Dùng lại biến đã có, không đặt tên mới cho cùng một thứ:

| Biến | service2 dùng khi |
|---|---|
| `CONFIG_SERVER_URL`, `EUREKA_URL` | luôn |
| `WEATHER_MONGODB_URI` | luôn (DB `weather_db`) |
| `HZ_CLUSTER_NAME`, `HZ_MEMBERS`, `HZ_PORT`, `HAZELCAST_ENABLED` | khi dùng Hazelcast (mục 8.1) |
| `JWT_SECRET` | chỉ khi chọn cách B (mục 6.3) |
| công tắc mới, vd. `FORECAST_SCHEDULER_ENABLED` **[ĐỀ XUẤT]** | khi có job; viết `${FORECAST_SCHEDULER_ENABLED:true}` trong cả hai yml |

- Thêm biến mới vào `.env.example` (kèm comment) và bảng "Cấu hình & biến môi trường" trong `../README.md`. Thêm `service2`
  vào comment của các dòng `CONFIG_SERVER_URL`, `EUREKA_URL`, Hazelcast trong `.env.example` khi service2 dùng chúng.
- Spring Boot **không tự đọc** `.env`: nạp vào shell trước khi chạy (Git Bash: `set -a; . ./.env; set +a`) hoặc khai trong
  Run Configuration của IDE.
- Biến đặt nhưng để trống (`VAR=`) ghi đè bằng chuỗi rỗng, không lấy mặc định.
- Không dùng `SERVER_PORT`. Đổi tham số khi chạy: `--app.forecast.max-days=7` hoặc `APP_FORECAST_MAX_DAYS=7`.

---

## 6. Bảo mật & người dùng

### 6.1 Gateway làm gì, service2 phải làm gì

`api-gateway/.../security/JwtAuthGlobalFilter.java` chạy cho mọi request:
- Luôn **xóa** `X-User-Id`, `X-User-Email`, `X-User-Roles` do client tự gửi.
- Đường dẫn **không** nằm trong `gateway.security.public-paths`: bắt buộc `Authorization: Bearer <access token>`.
  Thiếu token → 401 `gateway.token.missing`, token sai / hết hạn → 401 `gateway.token.invalid`.
- Token hợp lệ (kể cả trên đường dẫn public) → gắn header:

| Header | Giá trị |
|---|---|
| `X-User-Id` | claim `sub` = ObjectId hex của `weather_auth_db.users` (khớp `userId`, `createdBy`, `runBy`, `requestedBy` trong `weather_db`) |
| `X-User-Roles` | claim `roles` nối bằng dấu phẩy, **không** có tiền tố `ROLE_`, vd. `USER,ADMIN` |
| `X-User-Email` | chỉ khi token có email (người dùng đăng nhập bằng số điện thoại có thể không có) |

- Đường dẫn public: token sai hoặc không có thì coi là khách, không bao giờ 401.
- Không có header nào chứa họ tên (chỉ có trong claim `name` của JWT).

**Gateway chỉ xác thực, không kiểm vai trò.** Kiểm RESEARCHER / ADMIN, kiểm chủ sở hữu dữ liệu là việc của service2.
Header `X-User-*` chỉ đáng tin khi request đi qua gateway; gọi thẳng cổng 8082 thì giả được (service1 và hazelcast-service
chấp nhận điều này), nên không mở cổng service ra ngoài.

Vai trò (`authen-service/.../model/Role.java`): `USER`, `RESEARCHER`, `ADMIN`.

### 6.2 Phân quyền dự kiến [ĐỀ XUẤT, theo router FE]

| Nhóm | Ai được dùng | Kiểm ở đâu |
|---|---|---|
| `/api/v1/forecast/**` | mọi người, kể cả khách (FE cho khách vào `/forecast`) **[TEAM QUYẾT]** | gateway `public-paths` |
| `/api/v1/simulation/**` | RESEARCHER, ADMIN | service2 (`RoleGuard`) |
| `/api/v1/data/**` (xem) | RESEARCHER, ADMIN | service2 |
| `/api/v1/data/**` (thêm / sửa model, nguồn, đồng bộ) | ADMIN (FE chỉ hiện nút quản lý cho ADMIN) | service2 |
| `/api/v1/notifications/**` (nếu giao) | người đã đăng nhập | gateway (token) + service2 (có `X-User-Id`) |
| Dữ liệu của riêng người dùng (kịch bản, phiên, job xuất) | chủ sở hữu (`createdBy` / `runBy` / `requestedBy` = `X-User-Id`); ADMIN xem hết hay không **[TEAM QUYẾT]** | service2 (service impl) |

### 6.3 Đọc người dùng hiện tại

**Cách A (khuyến nghị, giống service1 và hazelcast-service):** không thêm `security-common`, đọc header gateway gắn.

```java
package com.weather.service2.constant;

/** Header định danh do api-gateway gắn sau khi xác thực JWT (client tự gửi sẽ bị gateway xóa). */
public final class UserHeaders {

    public static final String USER_ID = "X-User-Id";
    public static final String USER_EMAIL = "X-User-Email";
    public static final String USER_ROLES = "X-User-Roles";

    private UserHeaders() {
    }
}
```

```java
package com.weather.service2.constant;

/** Vai trò trong claim roles (authen-service model/Role). */
public final class Roles {

    public static final String USER = "USER";
    public static final String RESEARCHER = "RESEARCHER";
    public static final String ADMIN = "ADMIN";

    private Roles() {
    }
}
```

```java
package com.weather.service2.security;

import com.weather.commons.exception.AppException;

import java.util.Arrays;

/** Kiểm vai trò / đăng nhập theo header X-User-* do api-gateway gắn (cùng cách với hazelcast-service AdminGuard). */
public final class RoleGuard {

    private RoleGuard() {
    }

    /** 401 error.forbidden nếu X-User-Roles không có vai trò nào trong {@code allowed}. */
    public static void requireAny(String rolesHeader, String... allowed) {
        if (!hasAny(rolesHeader, allowed)) {
            throw AppException.forbidden("error.forbidden");
        }
    }

    /** 401 error.unauthorized nếu không có X-User-Id (request không đi qua gateway với token hợp lệ). */
    public static String requireUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw AppException.unauthorized("error.unauthorized");
        }
        return userId;
    }

    static boolean hasAny(String rolesHeader, String... allowed) {
        if (rolesHeader == null || rolesHeader.isBlank()) {
            return false;
        }
        return Arrays.stream(rolesHeader.split(","))
                .map(String::trim)
                .map(r -> r.startsWith("ROLE_") ? r.substring(5) : r)
                .anyMatch(r -> Arrays.stream(allowed).anyMatch(r::equalsIgnoreCase));
    }
}
```

Trong controller:

```java
@PostMapping("/scenarios")
@ResponseStatus(HttpStatus.CREATED)
public ApiResponse<ScenarioResponse> create(@Valid @RequestBody CreateScenarioRequest request,
                                            @RequestHeader(value = UserHeaders.USER_ID, required = false) String userId,
                                            @RequestHeader(value = UserHeaders.USER_ROLES, required = false) String roles) {
    RoleGuard.requireAny(roles, Roles.RESEARCHER, Roles.ADMIN);
    return ApiResponse.ok("simulation.scenario.created", messages.get("simulation.scenario.created"),
            simulationService.createScenario(request, RoleGuard.requireUser(userId)));
}
```

Service nhận `userId` dạng `String` qua tham số, không tự đọc header.

**Cách B (giống authen-service):** thêm `com.weather:security-common:1.0.0` + `jwt.secret` (cả hai yml) và **bắt buộc**
viết `config/SecurityConfig` theo mẫu `authen-service/.../config/SecurityConfig.java`, nhưng **không** chép nguyên chính sách
session: authen-service dùng `sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))` vì luồng
`oauth2Login(...)` cần session để lưu state/nonce. service2 không có OAuth2 nên:
- `@EnableWebSecurity`; tắt csrf, cors, formLogin, httpBasic;
- `sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))`; bỏ phần `oauth2Login(...)`;
- `permitAll` cho đường dẫn public, `/actuator/health`, `/error`; còn lại `authenticated()`;
- `addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)`;
- bean `FilterRegistrationBean<JwtAuthenticationFilter>` với `setEnabled(false)` (không đăng ký filter hai lần);
- entry point trả 401 dạng `ApiResponse` (authen-service tự viết `security/RestAuthenticationEntryPoint`, security-common không có);
- `@EnableMethodSecurity` nếu muốn `@PreAuthorize("hasRole('ADMIN')")` (filter gắn authority `ROLE_<role>`).

Controller nhận `@AuthenticationPrincipal JwtUserPrincipal principal` (`record (userId, email, fullName, roles)`).
Thêm `security-common` mà **không** có `SecurityConfig` thì Spring Boot khóa mọi endpoint bằng HTTP Basic với mật khẩu
sinh ngẫu nhiên, còn filter JWT không có tác dụng.

### 6.4 Lấy tài khoản RESEARCHER / ADMIN để thử

Đăng ký mới chỉ có vai trò `USER`. Trên máy dev, thêm vai trò bằng mongosh rồi **đăng nhập lại** để token mới mang vai trò:

```js
use weather_auth_db
db.users.updateOne({ email: "ban@vidu.com" }, { $push: { roles: { role: "ADMIN", assignedAt: new Date() } } })
```

Gọi thẳng service2 (cổng 8082, chỉ để dev) thì tự gửi header: `curl -H "X-User-Roles: ADMIN" http://localhost:8082/api/v1/data/sources`.

---

## 7. Database

### 7.1 Quy tắc chung

- service2 dùng DB **`weather_db`** (`WEATHER_MONGODB_URI`). **Không** nối `weather_auth_db` (của authen-service). Tham chiếu
  người dùng là chuỗi hex `userId`; không join giữa hai DB, kiểm tra ở tầng service.
- MongoDB local: 8.0 standalone, không replica set → **không dùng transaction nhiều document**. Thiết kế ghi sao cho chạy lại
  được (upsert theo unique index, trạng thái `QUEUED` → `RUNNING` → `COMPLETED` / `FAILED`).
- Validator `$jsonSchema` (`validationLevel: moderate`) chỉ do script `database/mongodb/02_init_weather_db.js` tạo, chỉ bắt
  buộc vài trường và **cho phép trường thêm**. Spring Data không ghi trường null (thiếu và `null` đều hợp lệ); cần luôn ghi
  trường null thì dùng `@Field(write = Field.Write.ALWAYS)` (mẫu `service1/.../model/RawWeatherIngestion`).
- Thời gian kiểu `date` UTC (`Instant`); riêng `daily_forecasts.forecastDate` là chuỗi `YYYY-MM-DD`.
- Tham chiếu `scenarioId`, `sessionId`, `modelVersionId`, `eventId` chấp nhận `ObjectId` hoặc chuỗi hex.
- `spring.data.mongodb.auto-index-creation: false`; model không có `@Indexed` / `@CompoundIndex` / `@TimeSeries`.

### 7.2 Collection có sẵn dành cho service2 (`02_init_weather_db.js`)

Trường **in đậm** là bắt buộc theo validator.

| Collection | Trường chính | Index (tên phải giữ nguyên) |
|---|---|---|
| `hourly_forecasts` | **regionCode**, **forecastTime**, **issuedAt**, **metrics**, **sourceType** (`AI_MODEL` / `EXTERNAL_API`), sourceCode, modelVersionId, createdAt | `ux_hourly_forecast` unique (regionCode, forecastTime, issuedAt, sourceType, sourceCode, modelVersionId); `ix_hourly_latest` (regionCode, forecastTime, issuedAt -1) |
| `daily_forecasts` | như trên, thời điểm là **forecastDate** (`YYYY-MM-DD`) | `ux_daily_forecast`, `ix_daily_latest` |
| `observed_weather_history` | **time-series**, không validator: `{ observedAt, meta: { regionCode, granularity: HOURLY / DAILY, sourceCode }, metrics }`, giữ lâu dài | `ix_history_region_time` (meta.regionCode, meta.granularity, observedAt -1) |
| `simulation_scenarios` | **name**, description, **createdBy**, targetZoneCode, targetRegionCode, period { start, end }, adjustedParams, baseline, customAreas [ { name, **polygon**, affectedRegionCodes, adjustedParams } ], **status** (`DRAFT` / `READY` / `ARCHIVED`), createdAt, updatedAt | `ix_scenarios_owner` (createdBy, createdAt -1); `geo_scenarios_areas` 2dsphere (customAreas.polygon) |
| `simulation_sessions` | **scenarioId**, **runBy**, modelVersionId, **status** (`QUEUED` / `RUNNING` / `COMPLETED` / `FAILED` / `CANCELLED`), forecastHours (≥ 1), note, errorMessage, createdAt, startedAt, finishedAt | `ix_sessions_scenario`, `ix_sessions_runby` |
| `simulation_results` | **sessionId**, **regionCode**, **forecastHour** (date), **predictedMetrics** | `ux_sim_results` unique (sessionId, forecastHour, regionCode) |
| `simulation_evaluations` | **sessionId**, **regionCode**, **evalTime**, **metricType**, predictedValue, actualValue, error (service tự tính) | `ux_sim_eval` unique (sessionId, regionCode, evalTime, metricType) |
| `meteorological_zones` | `_id` (chuỗi), **name**, geometry (Polygon / MultiPolygon, null được), description, regionCodes [] | `geo_zones_geometry` 2dsphere; `ix_zones_regions` |
| `ai_model_versions` | **name**, **version**, **purpose** (`FORECAST` / `SIMULATION` / `NOWCAST`), **status** (`DRAFT` / `TRAINING` / `TESTING` / `DEPLOYED` / `RETIRED`), metrics, artifactPath, changelog, deployedAt, createdBy, createdAt | `ux_models_name_version` unique (name, version) |
| `export_jobs` | **requestedBy**, **status** (`PENDING` / `RUNNING` / `COMPLETED` / `FAILED` / `EXPIRED`), **format** (`XLSX` / `CSV`), filterCriteria, resultFilePath, errorMessage, createdAt, finishedAt | `ix_export_owner` (requestedBy, createdAt -1) |
| `weather_data_sources` | `_id` = mã, **name**, **type**, **connectionMethod**, endpointUrl, coverageArea, config, **status**, lastSyncAt | – (seed 3 nguồn) |
| Nhóm 1.2 (nếu được giao) | `user_preferences` (`_id` = userId), `notification_settings`, `notification_events`, `user_notifications`, `audit_logs`, `user_search_histories` | xem script, mục "Người dùng", "Thông báo", "Hệ thống" |

Quy ước nguồn của dự báo: `sourceType = AI_MODEL` bắt buộc có `modelVersionId`; `EXTERNAL_API` bắt buộc có `sourceCode`.
Unique index có `issuedAt`, nên mỗi lượt phát hành giữ một bản; đọc bản mới nhất bằng `ix_*_latest`.

`metrics` dùng chung một bộ chỉ số (METRICS): `temp, feelsLike, humidity, cloudCover, windSpeed, windDirection, windGusts,
precipitation, rain, pressure, uvIndex, weatherCode` (số hoặc null), `isDay` (bool / int / null); được thêm trường khác.
service1 đã ghi thêm `precipitationProbability` (record `service1/.../model/WeatherMetrics`, có thể chép sang service2).
Đơn vị gốc: °C, km/h, mm, %.

### 7.3 Collection của service khác: chỉ đọc

| Collection | Chủ sở hữu | service2 có thể dùng để |
|---|---|---|
| `administrative_boundaries` | service1 | tên tỉnh từ mã, `$geoIntersects` để tìm tỉnh bị ảnh hưởng bởi vùng vẽ tay (index `geo_boundaries_geometry`) |
| `region_weather_current` | service1 | baseline "hiện tại" cho mô phỏng / trang Dự báo (`_id` = regionCode) |
| `raw_weather_ingestions` | service1 ghi mỗi lượt job | tra cứu, lọc cho tab Ingestion (UC5.1–5.2) |
| `weather_auth_db.*` | authen-service | **không dùng** |

Đọc thì tạo model `@Document` riêng trong service2 chỉ với trường cần và dùng projection. Không ghi vào các collection này.

### 7.4 `config/MongoConfig` và `config/MongoIndexInitializer`

- **`MongoConfig`**: chép nguyên `service1/.../config/MongoConfig.java` (đổi package). File này tắt `_class`
  (`DefaultMongoTypeMapper(null)`) vì `weather_db` là DB dùng chung theo hợp đồng, và đọc số 0/1 vào `Boolean`
  (`metrics.isDay`).
- **`MongoIndexInitializer`**: nơi duy nhất tạo collection / index của service2, idempotent, tên index trùng script.

```java
package com.weather.service2.config;

import com.mongodb.MongoCommandException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.IndexOptions;
import com.weather.service2.constant.MongoCollections;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Tạo index của weather_db mà service2 dùng (idempotent). Nguồn chuẩn về index của service2
 * (auto-index-creation=false); tên index phải khớp database/mongodb/02_init_weather_db.js.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class MongoIndexInitializer implements ApplicationRunner {

    public static final String UX_MODELS_NAME_VERSION = "ux_models_name_version";

    private final MongoTemplate mongoTemplate;

    @Override
    public void run(ApplicationArguments args) {
        ensureIndex(MongoCollections.AI_MODEL_VERSIONS, new Document("name", 1).append("version", 1),
                new IndexOptions().name(UX_MODELS_NAME_VERSION).unique(true));
        ensureIndex(MongoCollections.HOURLY_FORECASTS,
                new Document("regionCode", 1).append("forecastTime", 1).append("issuedAt", -1),
                new IndexOptions().name("ix_hourly_latest"));
        // ... mọi index khác của collection service2 dùng
    }

    /** Tạo index nếu chưa có index cùng tên; index trùng key khác tên / khác option chỉ ghi cảnh báo. */
    private void ensureIndex(String collection, Document keys, IndexOptions options) {
        MongoCollection<Document> coll = mongoTemplate.getCollection(collection);
        try {
            for (Document idx : coll.listIndexes()) {
                if (options.getName().equals(idx.getString("name"))) {
                    return;
                }
            }
            coll.createIndex(keys, options);
            log.info("Đã tạo index {}.{}", collection, options.getName());
        } catch (MongoCommandException e) {
            if (e.getErrorCode() == 85 || e.getErrorCode() == 86) {
                log.warn("Index {}.{} trùng định nghĩa đã có, giữ nguyên: {}", collection, options.getName(), e.getErrorMessage());
            } else {
                throw e;
            }
        }
    }
}
```

- `AI_MODEL_VERSIONS`, `HOURLY_FORECASTS` là hằng cần thêm vào `constant/MongoCollections` (mục 4.1 mới có
  `WEATHER_DATA_SOURCES`). Tên index dùng lại ở nơi khác (vd. đổi `DuplicateKeyException` thành lỗi nghiệp vụ) thì khai
  thành hằng `public static final` như `UX_MODELS_NAME_VERSION`, giống authen-service.
- `ensureIndex` chép từ service1. `ApplicationRunner` + `@Order(HIGHEST_PRECEDENCE)` là cách của authen-service.
- `ApplicationRunner` chạy **sau** khi Tomcat đã nhận request. Nếu request đầu tiên đã cần index (2dsphere cho
  `$geoIntersects`, unique để phát hiện trùng) thì gọi từ `SmartInitializingSingleton` như `service1/.../seeder/GeoSeeder`.
- Collection time-series (`observed_weather_history`) do script tạo. Nếu service2 ghi vào đó thì nên tự tạo khi chưa có,
  như service1 làm với `weather_grid_data` trong `MongoIndexInitializer`.
- Tiền tố tên index: `ux_` unique, `ix_` thường, `geo_` 2dsphere, `ttl_` TTL.

### 7.5 Thêm collection / trường mới

1. Script `database/mongodb/02_init_weather_db.js`: thêm `define('<ten_collection>', schema([...bắt buộc], {...}), [[keys, { name }]])`
   vào đúng nhóm. Script chạy lại được nhiều lần.
2. Cùng index (cùng tên) trong `config/MongoIndexInitializer` của service2.
3. Hằng trong `constant/MongoCollections`, model `@Document`, repository.
4. Cập nhật bảng collection và số lượng collection trong `database/mongodb/README.md`.
5. Trường mới trong collection có sẵn (vd. `tempMin`, `tempMax` trong `daily_forecasts.metrics`): validator cho phép, nhưng
   vẫn ghi lại trong comment của script và README DB để các service hiểu cùng một hình dạng.

Không sửa validator / index của collection mà service khác sở hữu khi chưa thống nhất với người làm service đó.

---

## 8. Cache, gọi service khác, job định kỳ

### 8.1 Cache Hazelcast (chỉ khi cần)

Cụm `weather-twin` do hazelcast-service chạy (member cổng 5701). service1 kết nối bằng **client**. Map
`forecast-hourly` (TTL 1800 s, comment "khóa: regionCode hoặc regionCode:issuedAt") đã khai trong
`hazelcast-service/src/main/resources/hazelcast.yaml` nhưng chưa service nào dùng.

Làm giống service1:
1. pom: thêm `com.hazelcast:hazelcast` (không ghi version). Chép từ `service1/pom.xml` property `hazelcast.jvm.args`,
   `<jvmArguments>` của spring-boot-maven-plugin, `<argLine>` của maven-surefire-plugin và `manifestEntries` của
   maven-jar-plugin (cờ `--add-opens` cho JDK 17+).
2. `src/main/resources/hazelcast-client.yaml`: chép từ service1, đổi `instance-name: service2-client`. Giữ `async-start: true`,
   `reconnect-mode: ASYNC`, `cluster-connect-timeout-millis: -1`, `hazelcast.client.invocation.timeout.seconds: 3` để
   service2 vẫn lên khi hazelcast-service tắt.
3. `config/HazelcastClientConfig`: chép từ service1. Bean `ClientConfig` ghi đè tên cụm / member từ `app.cache.cluster.*`
   (YAML của Hazelcast không đọc được biến môi trường).
4. `AppProperties.Cache` / `Cluster` và khối yml `app.cache` (`hazelcast-enabled: ${HAZELCAST_ENABLED:true}`,
   `cluster.name: ${HZ_CLUSTER_NAME:weather-twin}`, `members: ${HZ_MEMBERS:127.0.0.1}`, `port: ${HZ_PORT:5701}`, `port-count: 3`),
   thêm `management.health.hazelcast.enabled: false` (cụm tắt không làm service DOWN), ở cả hai yml.
5. `cache/`: chép `service1/.../cache/GeoCache.java` (đổi tên cho phù hợp). Lớp này cache 2 tầng (IMap + LRU bộ nhớ), lưu
   **chuỗi JSON** (member không cần class của service2), lỗi Hazelcast chỉ ghi log.
6. Tên map trong `constant/CacheNames`. Map mới thì khai trong `hazelcast.yaml` của hazelcast-service (TTL, kích thước);
   không khai thì map rơi vào cấu hình `default` (không TTL, LRU 50000).
7. Test: thêm `spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.hazelcast.HazelcastAutoConfiguration` và
   `app.cache.hazelcast-enabled=false` vào `@SpringBootTest(properties)`.

Bẫy (Spring Boot 3.2.4, `HazelcastAutoConfiguration`):
- Thiếu bean `ClientConfig` (bước 3) và thiếu luôn `hazelcast-client.yaml` (bước 2) thì Spring Boot **không tạo**
  `HazelcastInstance` nào. `ObjectProvider<HazelcastInstance>.getIfAvailable()` trong `GeoCache` trả null, service
  **âm thầm** chỉ dùng cache bộ nhớ và không kết nối cụm (không có lỗi khi khởi động).
- **Không** đặt `hazelcast.yaml` / `hazelcast.yml` / `hazelcast.xml` vào service2 (gốc classpath hay thư mục làm việc),
  không khai bean `com.hazelcast.config.Config`, không đặt `spring.hazelcast.config` (trỏ tới file member) hay system
  property `hazelcast.config`. Có một trong các thứ đó mà không có cấu hình client thì Spring Boot tạo **member nhúng**
  trong service2 thay vì client. File `hazelcast.yaml` chỉ thuộc hazelcast-service.

Cách dùng trong Impl (mẫu `service1/.../service/impl/WeatherSnapshotServiceImpl`):

```java
return cache.getJson(CacheNames.FORECAST_HOURLY, regionCode, HourlyForecastResponse.class).orElseGet(() -> {
    HourlyForecastResponse r = loadFromMongo(regionCode);
    cache.putJson(CacheNames.FORECAST_HOURLY, regionCode, r, null);   // ttl null: TTL mặc định của map trên cụm
    return r;
});
```

### 8.2 Gọi API bên ngoài: `client/`

Ví dụ nguồn dự báo Open-Meteo (nếu team chốt câu hỏi 1.4.2). `OpenMeteoClient` của service1 **chỉ** lấy thời tiết hiện tại
(`current`), không lấy hourly / daily, nên service2 cần client riêng.
- Bean `RestClient` cho từng nguồn trong `config/HttpClientConfig` (timeout, User-Agent lấy từ `app.*`), mẫu
  `service1/.../config/HttpClientConfig.java`.
- `client/XxxClient` (`@Component`) nhận bean bằng `@Qualifier("<tenBean>")`, tự thử lại theo `app.*.retries` /
  `retry-backoff`, kiểu kết quả của nguồn để lồng trong client. Mẫu `service1/.../client/OpenMeteoClient.java`.
- Chỉ gọi nguồn ngoài trong **job nền** (mục 8.4), ghi kết quả vào Mongo. API người dùng chỉ đọc Mongo / cache.
- Nguồn có rate limit / hay lỗi: Resilience4j (`resilience4j-circuitbreaker`, `resilience4j-ratelimiter` 2.2.0 qua property
  `resilience4j.version`), mẫu `service1/.../config/ResilienceConfig` + `client/GuardedCall`.
- Lỗi nội bộ của client là exception riêng trong `exception/` (mẫu `OpenMeteoException`), job tự bắt, không trả ra client.
- Unit test client không cần Spring: `new XxxClient(RestClient.create(), new ObjectMapper(), new AppProperties())`
  (mẫu `OpenMeteoClientTest`). Test tích hợp trỏ URL nguồn về stub server (mẫu `service1/src/test/.../support/StubServer`).

### 8.3 Gọi service khác [TEAM QUYẾT]

Repo **chưa có** lời gọi HTTP nào giữa các service. Hai cách:
- **Đọc thẳng `weather_db`** (DB dùng chung theo hợp đồng): model riêng chỉ đọc + projection (mục 7.3). Không qua mạng,
  là cách đơn giản nhất cho tên tỉnh, baseline, ingestion.
- **Gọi API service1 qua Eureka [ĐỀ XUẤT, chưa thử trong repo]**: `spring-cloud-starter-netflix-eureka-client` đã kéo theo
  `spring-cloud-loadbalancer` (có trong jar của service1). Khai một bean `RestClient.Builder` gắn `@LoadBalanced` trong
  `config/HttpClientConfig`, viết `client/Service1Client` với base URL `http://SERVICE1` lấy từ `app.*`. Gọi thẳng như vậy không
  qua gateway nên **không** có `X-User-*`; chỉ nên gọi endpoint không cần danh tính.

### 8.4 Job định kỳ: `scheduler/`

1. Thêm `@EnableScheduling` vào `Service2Application`. Có nhiều job thì đặt `spring.task.scheduling.pool.size`.
2. Chép `service1/.../scheduler/JobLockManager`, `model/JobLock`, `repository/JobLockRepository` sang service2. Collection
   `job_locks` dùng chung trong `weather_db` (`_id` = `"<job>:<mốc lượt ISO-8601>"`, TTL `ttl_job_locks` 2 ngày). Job của
   service2 chỉ cần tên khác tên job của service1 (`PROVINCE_CURRENT`, `GRID_CURRENT`).
3. Tên job trong `constant/` (vd. `ForecastJobs.HOURLY`), cron / slot / công tắc trong `AppProperties` (mục 5.1).
4. Scheduler chỉ lên lịch; nghiệp vụ nằm ở service (interface):

```java
package com.weather.service2.scheduler;

import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.ForecastJobs;
import com.weather.service2.service.ForecastIngestionService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Lịch nạp dự báo. Mỗi lượt được giành qua JobLockManager nên chạy nhiều instance cũng chỉ nạp một lần. */
@Component
public class ForecastScheduler {

    private final ForecastIngestionService ingestion;
    private final JobLockManager jobLockManager;
    private final AppProperties.Forecast props;

    public ForecastScheduler(ForecastIngestionService ingestion, JobLockManager jobLockManager, AppProperties props) {
        this.ingestion = ingestion;
        this.jobLockManager = jobLockManager;
        this.props = props.getForecast();
    }

    @Scheduled(cron = "${app.forecast.cron:0 0 * * * *}", zone = "${app.forecast.timezone:Asia/Ho_Chi_Minh}")
    public void hourlyJob() {
        if (props.isSchedulerEnabled() && jobLockManager.tryAcquire(ForecastJobs.HOURLY, props.getSlot(), Instant.now())) {
            ingestion.runHourlyJob();
        }
    }
}
```

- `slot` phải bằng chu kỳ cron (cron mỗi giờ → slot 1h).
- Lượt chạy lúc khởi động (nếu cần) làm như `WeatherScheduler.run(ApplicationArguments)`: chạy trên executor riêng để
  không chặn startup.
- Job nên ghi một bản `raw_weather_ingestions` cho mỗi lượt (trường bắt buộc: `sourceCode`, `dataType`, `collectedAt`,
  `status`) để tab Ingestion của FE thấy được, như service1 làm.
- Test: tắt job bằng `app.forecast.scheduler-enabled=false` trong `@SpringBootTest(properties)`.
- Luồng không có request (scheduler) dùng locale mặc định `vi`.

---

## 9. Đa ngôn ngữ

- File: `src/main/resources/i18n/messages.properties` (tiếng Việt, mặc định) + `i18n/messages_en.properties`, UTF-8, **cùng
  bộ khóa**. `commons/.../config/I18nConfig` nạp `i18n/messages` (của service, đứng trước nên ghi đè được) rồi
  `i18n/common`.
- Ngôn ngữ lấy từ header `Accept-Language` (`vi`, `en`; không có hoặc không hỗ trợ thì dùng `vi`). FE luôn gửi header này
  theo ngôn ngữ giao diện.
- Khóa có tiền tố theo nhóm, đuôi camelCase: `forecast.region.notFound`, `simulation.scenario.notFound`,
  `simulation.period.invalid`, `data.model.notFound`, `notification.notFound`. Khóa vừa là `code` trả cho client, vừa là khóa
  tra message.
- Khóa chung có sẵn trong commons, không khai lại: `error.validation`, `error.body.invalid`, `error.param.invalid`,
  `error.notFound`, `error.methodNotAllowed`, `error.mediaType`, `error.badRequest`, `error.internal`, `error.unauthorized`,
  `error.forbidden`, `error.tooManyRequests`, `error.serviceUnavailable`.
- Dùng trong code:
  - lỗi: `throw AppException.notFound("forecast.region.notFound", regionCode);`
  - validation: `@NotBlank(message = "{simulation.name.required}")`
  - chuỗi đã dịch trong response: inject `com.weather.commons.i18n.Messages`, gọi `messages.get("khoa", args...)`. Thiếu khóa
    thì trả lại chính khóa, nên test nên kiểm cả `$.message`.
- Không đưa dữ liệu vào bundle (tên tỉnh, tên kịch bản, tên nguồn). Trả **mã enum thô** (status, type, severity, purpose,
  action); FE tự dịch nhãn từ mã.
- Nội dung thông báo (`notification_events.title` / `content`) đang là chuỗi một ngôn ngữ. Lưu khóa + tham số để dịch theo
  `Accept-Language`, hay lưu sẵn hai ngôn ngữ: **[TEAM QUYẾT]**.
- Thử: gửi `.header("Accept-Language", "en")` trong MockMvc và kiểm `$.message`.

---

## 10. Test & chạy

### 10.1 Lớp nền test: `service2/src/test/java/com/weather/service2/support/AbstractIntegrationTest.java`

Chép từ `service1/src/test/.../support/AbstractIntegrationTest.java`, đổi tiền tố DB và bỏ phần chưa dùng:

```java
package com.weather.service2.support;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

/**
 * Nền cho test tích hợp: MongoDB cục bộ với DB tạm wf_test_s2_&lt;random&gt; (bị drop khi context đóng).
 */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false"
        // có Hazelcast: "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.hazelcast.HazelcastAutoConfiguration",
        //               "app.cache.hazelcast-enabled=false"
        // có job:       "app.forecast.scheduler-enabled=false"
})
@AutoConfigureMockMvc
@Import(AbstractIntegrationTest.DropTestDatabase.class)
public abstract class AbstractIntegrationTest {

    public static final String DB_PREFIX = "wf_test_s2_";
    public static final String DB_NAME = DB_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 10);

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected MongoTemplate mongo;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", () -> "mongodb://localhost:27017/" + DB_NAME);
    }

    /** Drop DB tạm khi context test đóng, kể cả khi test lỗi; chặn chạy nhầm DB khác. */
    @TestConfiguration
    static class DropTestDatabase {

        @Bean
        DbDropper dbDropper(MongoTemplate mongo) {
            if (!mongo.getDb().getName().startsWith(DB_PREFIX)) {
                throw new IllegalStateException("Test chỉ được chạy trên DB " + DB_PREFIX + "*: " + mongo.getDb().getName());
            }
            return new DbDropper(mongo.getDb().getName());
        }
    }

    static class DbDropper {
        private final String name;

        DbDropper(String name) {
            this.name = name;
        }

        @PreDestroy
        void drop() {
            try (MongoClient client = MongoClients.create("mongodb://localhost:27017")) {
                client.getDatabase(name).drop();
            }
        }
    }
}
```

- Test cần **MongoDB thật ở `localhost:27017`** (dự án không dùng Testcontainers / Mongo nhúng). Không có profile test,
  không có `src/test/resources/application.yml`: test dùng `src/main/resources/application.yml` + `properties` ở trên.
- DB tạm trống, chưa có validator của script: test tự chèn dữ liệu cần (vd. `mongo.insert(...)` trong `@BeforeEach`).
- Mọi test class kế thừa cùng lớp nền nên dùng chung một Spring context (chạy nhanh).
- Gửi danh tính như gateway: `.header("X-User-Id", "65f000000000000000000001")`, `.header("X-User-Roles", "USER,ADMIN")`.
- Nguồn ngoài: trỏ URL về stub server (`service1/src/test/.../support/StubServer.java`, dùng `com.sun.net.httpserver`).

### 10.2 Lệnh Maven (chạy ở thư mục gốc backend)

```bash
mvn -pl service2 -am clean install                 # build service2 + module nó phụ thuộc (commons), chạy test
mvn -pl service2 -am test -Dtest=DataSourceApiTest -Dsurefire.failIfNoSpecifiedTests=false   # một test class
mvn -pl service2 -am -DskipTests package           # chỉ đóng gói
mvn clean install                                  # toàn bộ dự án (trước khi tạo PR)
```

### 10.3 Chạy

Yêu cầu: JDK 17+ (dự án đã chạy thử trên JDK 22), Maven, MongoDB 8 tại `localhost:27017`, đã chạy script:

```bash
mongosh "mongodb://localhost:27017" --file database/mongodb/01_init_weather_auth_db.js
mongosh "mongodb://localhost:27017" --file database/mongodb/02_init_weather_db.js
mongosh "mongodb://localhost:27017" --file database/mongodb/03_seed_weather_db.js
```

**Chỉ service2** (không cần config-service / Eureka):

```bash
java -jar service2/target/service2-1.0.0.jar --spring.cloud.config.enabled=false --eureka.client.enabled=false
curl -H "X-User-Roles: ADMIN" http://localhost:8082/api/v1/data/sources
```

**Cả hệ thống**, theo thứ tự (mỗi service chờ service trước sẵn sàng):
`service-registry` (8761) → `config-service` (8888) → `hazelcast-service` (8083 / 5701) → `authen-service` (8084) →
`service1` (8081) → **`service2` (8082)** → `api-gateway` (8080).

```bash
java -jar service-registry/target/service-registry-1.0.0.jar
java -jar config-service/target/config-service-1.0.0.jar
# ... tương tự cho các service còn lại, service2 trước api-gateway
```

Gọi qua gateway như FE:

```bash
curl -X POST http://localhost:8080/api/v1/auth/login -H "Content-Type: application/json" \
     -d '{"identifier":"ban@vidu.com","password":"..."}'          # lấy data.accessToken
curl http://localhost:8080/api/v1/data/sources -H "Authorization: Bearer <accessToken>" -H "Accept-Language: en"
```

- Kiểm đăng ký Eureka: mở `http://localhost:8761`, phải thấy `SERVICE2`.
- Sửa yml trong config-service mà không thấy tác dụng: build lại + khởi động lại config-service (cấu hình nằm trong jar),
  sau đó khởi động lại service2 (và api-gateway nếu sửa route).
- Kinh nghiệm của nhóm: gateway trả 500 vì Eureka còn giữ instance cũ thì khởi động lại service-registry.
- FE (`weather_forecast_frontend`) gọi `http://localhost:8080/api/v1`.

---

## 11. API mà FE đang chờ

Toàn bộ mục này là **[ĐỀ XUẤT]**, dựng từ dữ liệu mock của FE và collection trong DB. Chốt với người làm FE trước khi code.

### 11.1 Quy ước chung với FE

- FE gọi qua `src/services/axiosClient.js` (`baseURL = /api/v1`, timeout 15 s), gửi `Accept-Language` và
  `Authorization: Bearer`. Gặp 401 thì tự gọi `/auth/refresh` một lần rồi gửi lại.
- Mỗi nhóm API một file `src/services/<tên>Api.js` (mẫu `mapApi.js`), hàm trả `res.data?.data`. FE xử lý lỗi theo `code`.
- Trả **mã enum thô**, FE tự dịch nhãn. Thời tiết trả `weatherCode` + `isDay` (FE đổi sang icon bằng `utils/weatherCode.js`
  → `describeWeather`), hướng gió trả độ (FE có `windDirectionLabel`). Mock đang dùng `condition` dạng chuỗi và
  `rainChance`: backend dùng `weatherCode` / `isDay` và `precipitationProbability`.
- Đơn vị gốc °C, km/h, mm, %. FE tự đổi °F, m/s theo tùy chọn.
- Vùng chọn theo **mã tỉnh 2 chữ số** (`regionCode`, mặc định `01` Hà Nội). Danh sách tỉnh FE lấy từ service1.
- Thời gian ISO-8601; ngày dạng `YYYY-MM-DD`.
- Phân trang: các bảng FE hiện tự phân trang phía trình duyệt (8 dòng / trang). Nếu backend phân trang thì cần chốt một hình
  dạng chung, vd. `{ items, page, size, total }` **[TEAM QUYẾT]**.

### 11.2 Theo từng trang

| Trang FE | Mock thay thế | Endpoint | Collection |
|---|---|---|---|
| `/forecast` | `getProvinceWeather(province)` (`mocks/weatherData.js`) | `GET /api/v1/forecast/{regionCode}/hourly?hours=24`; `GET /api/v1/forecast/{regionCode}/daily?days=7` (hoặc 10); `GET /api/v1/forecast/{regionCode}/compare?date=YYYY-MM-DD`; tùy chọn `GET /api/v1/forecast/{regionCode}` gộp cả ba | `hourly_forecasts`, `daily_forecasts`, `observed_weather_history` |
| `/forecast` (khối "hiện tại") | `current` của mock | dùng lại service1 `GET /api/v1/map/weather/all?level=province` hoặc đọc `region_weather_current` | `region_weather_current` |
| `/simulation` | form + `AI_MODELS` + `getProvinceWeather` | `POST /api/v1/simulation/scenarios`; `GET /api/v1/simulation/scenarios`; `GET` / `PUT` / `DELETE` (hoặc ARCHIVE) `/api/v1/simulation/scenarios/{id}`; `POST /api/v1/simulation/scenarios/{id}/runs` (tạo phiên `QUEUED`, trả `sessionId`); `GET /api/v1/simulation/sessions/{sessionId}` (trạng thái cho thanh tiến độ); `GET /api/v1/simulation/sessions/{sessionId}/results?hour=`; `GET /api/v1/simulation/sessions/{sessionId}/evaluation`; `GET /api/v1/simulation/zones` | `simulation_*`, `meteorological_zones`, `ai_model_versions` |
| `/data` → Ingestion | `buildIngestions` | `GET /api/v1/data/ingestions?from=&to=&regionCode=&sourceCode=&status=` | `raw_weather_ingestions` |
| `/data` → Xuất Excel | `utils/exportCsv` (CSV phía trình duyệt) | `POST /api/v1/data/exports` `{ format, filterCriteria }`; `GET /api/v1/data/exports/{id}`; `GET /api/v1/data/exports/{id}/file` (câu hỏi 1.4.7) | `export_jobs` |
| `/data` → Models | `AI_MODELS` | `GET /api/v1/data/models`; `POST /api/v1/data/models`, `PATCH /api/v1/data/models/{id}` (ADMIN, "Kích hoạt" = `{ "status": "DEPLOYED" }`) | `ai_model_versions` |
| `/data` → Sources | `DATA_SOURCES` | `GET /api/v1/data/sources`; `POST` / `PATCH /api/v1/data/sources/{code}` (ADMIN); `POST /api/v1/data/sources/{code}/sync` | `weather_data_sources` |
| `/notifications`, chuông thông báo (nếu giao) | `INITIAL_NOTIFICATIONS` (`NotificationContext`) | `GET /api/v1/notifications?unread=true`; `GET /api/v1/notifications/unread-count`; `PATCH /api/v1/notifications/{id}/read`; `POST /api/v1/notifications/read-all`; `DELETE /api/v1/notifications/{id}`; `GET` / `PUT /api/v1/notifications/settings` | `notification_events` + `user_notifications`, `notification_settings` |
| `/account` → Tùy chọn (nếu giao) | localStorage (`PreferencesContext`) | `GET` / `PUT /api/v1/preferences` | `user_preferences` |
| `/admin` → Nhật ký (nếu giao) | `AUDIT_LOGS` | `GET /api/v1/audit-logs?from=&to=&q=&action=&result=` (ADMIN) | `audit_logs` |

`/admin` → Người dùng (`ADMIN_USERS`) thuộc authen-service (mục 1.3). `RolesTab` không cần API.

### 11.3 Hình dạng dữ liệu

**Dự báo** (thay `getProvinceWeather`; `province` FE đã có từ service1):

```json
{ "regionCode": "01", "issuedAt": "2026-10-01T03:00:00Z",
  "source": { "sourceType": "EXTERNAL_API", "sourceCode": "OPEN_METEO", "modelVersionId": null },
  "hourly": [ { "time": "2026-10-01T04:00:00Z", "temp": 29.4, "precipitationProbability": 40, "precipitation": 0.2,
                "cloudCover": 63, "humidity": 78, "windSpeed": 11, "windDirection": 135, "weatherCode": 3, "isDay": true } ],
  "daily":  [ { "date": "2026-10-01", "tempMin": 24, "tempMax": 31, "precipitationProbability": 60, "humidity": 80,
                "windSpeed": 14, "weatherCode": 61, "confidence": "HIGH" } ],
  "compare": { "yesterday": { "temp": 27, "tempMax": 31, "tempMin": 24, "humidity": 79, "precipitation": 3.4,
                              "windSpeed": 10, "precipitationProbability": 70 },
               "today": { "...": "như yesterday" },
               "yesterdayHourly": [ "24 phần tử như hourly, 00:00–23:00" ], "todayHourly": [ "..." ] } }
```

- `hourly`: 24 phần tử từ giờ hiện tại. `daily`: tối đa 10 phần tử từ hôm nay (FE có tab 7 và 10 ngày).
- FE tự tính chênh lệch và nhận xét của tab So sánh.
- `tempMin` / `tempMax` / `precipitationProbability` theo ngày, `confidence` (`HIGH` / `MEDIUM` / `LOW`) chưa có trong DB;
  `CurrentHero` hiển thị các thẻ wind (+ hướng), `uvIndex`, `humidity`, `rainChance`, `pressure`, `visibility`; trong đó
  `pressure`, `uvIndex`, `visibility` chưa có nguồn thu (`OpenMeteoClient.CURRENT_VARIABLES` của service1 không lấy;
  `visibility` cũng chưa có trong METRICS của DB) (câu hỏi 1.4.6). `aqi` chỉ có trong mock `src/mocks/weatherData.js`,
  FE chưa hiển thị.

**Tạo kịch bản mô phỏng** (từ form `SimulationPage`):

```json
{ "name": "Sóng nhiệt T8/2026", "description": null,
  "targetRegionCode": "01", "targetZoneCode": null,
  "customAreas": [ { "name": null, "polygon": { "type": "Polygon",
                     "coordinates": [[[105.7,21.1],[105.9,21.1],[105.9,20.9],[105.7,21.1]]] } } ],
  "period": { "start": "2026-10-01T05:00:00Z", "end": "2026-10-04T05:00:00Z" },
  "adjustedParams": { "temp": 2.0, "humidity": -5, "rain": 0, "wind": 0 },
  "modelVersionId": "<id trong ai_model_versions>" }
```

- `targetRegionCode` và `customAreas` loại trừ nhau. FE vẽ vùng theo `[lat, lon]`: phải đổi sang `[lon, lat]` và đóng vòng
  polygon. Backend nên tự tính `affectedRegionCodes` bằng `$geoIntersects` trên `administrative_boundaries` thay vì tin FE.
- Ý nghĩa tham số trên form: `temp` cộng thêm −5…+5 °C (bước 0.5), `humidity` cộng −20…+20 điểm %, `rain` và `wind` thay đổi
  −50…+50 % (nhân).
- Mỗi lần chạy là một `simulation_sessions` (`forecastHours` = số giờ của `period`), mỗi (giờ × tỉnh) là một
  `simulation_results.predictedMetrics`.

**Kết quả mô phỏng theo giờ** (`SimulationResult.jsx`, thanh trượt giờ `0…forecastHours`):

```json
{ "sessionId": "…", "scenarioName": "…", "model": { "id": "…", "name": "TwinSim", "version": "0.9.0" },
  "start": "2026-10-01T05:00:00Z", "forecastHours": 72, "hour": 36, "time": "2026-10-02T17:00:00Z",
  "regions": [ { "regionCode": "01", "regionName": "Hà Nội",
                 "baseline":  { "temp": 30.1, "humidity": 75, "precipitation": 0.0, "windSpeed": 12 },
                 "predicted": { "temp": 32.0, "humidity": 70, "precipitation": 0.0, "windSpeed": 12 } } ] }
```

**Dữ liệu & AI**:

| Phần tử | Trường |
|---|---|
| Ingestion | `{ id, sourceCode, sourceName, dataType, regionCode, regionName, collectedAt, status, errorMessage, processedAt }` (FE lọc theo khoảng ngày, vùng – có giá trị `SEA` cho vùng biển –, nguồn, trạng thái; sắp `collectedAt` giảm dần) |
| Model | `{ id, name, version, purpose, status, metrics: { mae }, deployedAt, changelog }` |
| Source | `{ code, name, type, connectionMethod, coverageArea, status, lastSyncAt }` (mục 4) |

**Thông báo** (nếu giao): `{ items: [ { id, eventId, type, severity, title, content, regionCode, regionName, createdAt, isRead } ], unreadCount }`.
FE cần `regionName` (DB chỉ có `regionCode`). "Xóa" gợi ý là xóa bản `user_notifications` của người đó.
Ánh xạ tùy chọn FE → `notification_settings`: `severeWeather` → `SEVERE_WEATHER`, `simulationDone` → `SIMULATION`,
`systemUpdate` → `SYSTEM`; kênh `inApp` / `email` / `sms` → `IN_APP` / `EMAIL` / `SMS`.

**Tùy chọn** (nếu giao): `{ defaultRegionCode, tempUnit: "C" | "F", windUnit: "kmh" | "ms", language: "vi" | "en", themeMode: "auto" | "light" | "dark", watchedRegionCodes }`.

---

## 12. Checklist trước khi tạo PR

**Phân lớp & đặt tên**
- [ ] Controller không chứa nghiệp vụ, chỉ inject **interface** service; mọi bean khác cũng vậy.
- [ ] Service là interface có Javadoc (làm gì, lỗi nào → khóa nào); cài đặt ở `service/impl/*ServiceImpl`.
- [ ] `MongoTemplate` / `Criteria` / `Update` / `org.bson.*` chỉ có trong `repository/` và `config/`.
- [ ] Mỗi collection một model `@Document(collection = MongoCollections.X)` và một repository; truy vấn có projection.
- [ ] Không `save()` / `saveAll()` để cập nhật; ghi hàng loạt bằng một `bulkOps`.
- [ ] Mọi chuyển đổi model ↔ DTO nằm trong `mapper/` (thuần, không I/O); không MapStruct.
- [ ] Mọi lời gọi HTTP ra ngoài nằm trong `client/`; không gọi nguồn ngoài trong luồng request của người dùng.
- [ ] Tên đúng hậu tố (`*Controller`, `*Service`, `*ServiceImpl`, `*Repository`, `*Request`, `*Response`, `*Mapper`, `*Client`, `*Utils`, `*Config`, `*Properties`); không để package rỗng.

**Không hardcode**
- [ ] Đường dẫn API, tên collection, tên map cache, tên header, tên job ở `constant/`.
- [ ] Tham số tinh chỉnh ở `AppProperties` (`app.*`, mặc định + Javadoc); URL hạ tầng / secret là biến môi trường có mặc định dev.

**i18n**
- [ ] Mọi lỗi trả client là `AppException("<nhóm>.<khóa>")` hoặc lỗi chung của commons; validation dùng `message = "{khoa}"`.
- [ ] Khóa mới có ở **cả** `messages.properties` (vi) và `messages_en.properties` (en).

**Cấu hình**
- [ ] Khóa mới có ở **cả hai** yml (`service2/src/main/resources/application.yml` và `config-service/.../config/service2/application.yml`), cùng giá trị / cùng biến môi trường.
- [ ] Route / `public-paths` / `exposed-headers` mới đã thêm vào `config-service/.../config/api-gateway/application.yml`.
- [ ] Biến môi trường mới đã thêm vào `.env.example` và bảng biến môi trường trong `../README.md`.

**Bảo mật**
- [ ] Endpoint của RESEARCHER / ADMIN có kiểm vai trò trong service2 (gateway không kiểm).
- [ ] Dữ liệu riêng của người dùng có kiểm chủ sở hữu theo `X-User-Id`.

**Database**
- [ ] Collection / index mới có trong `02_init_weather_db.js`, `config/MongoIndexInitializer` (cùng tên) và `database/mongodb/README.md`.
- [ ] Không ghi vào collection của service1, không nối `weather_auth_db`.

**Test & build**
- [ ] Có test tích hợp cho endpoint mới (thành công, 401 / 404 / 400, kiểm `$.code`), kế thừa `AbstractIntegrationTest`.
- [ ] `mvn clean install` ở thư mục gốc chạy qua (service2 nằm trong reactor, lỗi sẽ làm hỏng build cả dự án).

**Tài liệu**
- [ ] Cập nhật `../README.md`: dòng `service2` trong bảng Module (thay "(chưa triển khai)" bằng mô tả), cây package của service2 trong mục "Các service khác", cột "Dùng ở" của bảng biến môi trường, thứ tự khởi động (thêm service2 trước api-gateway).
- [ ] Cập nhật README này khi quyết định của mục 1.4 đã chốt (bỏ nhãn [ĐỀ XUẤT] / [TEAM QUYẾT] tương ứng).

**Git**
- [ ] Mỗi chức năng một nhánh `feature/service2-<chức-năng>` tách từ `main`; PR vào `main`.
- [ ] Không commit `.env`, secret, thư mục `target/`.

---

## 13. Module Dự báo (M2) đã triển khai: thông số, API, lịch & hạn mức

Phần này mô tả code đang chạy của UC2.3–2.5 (`ForecastController`, `/api/v1/forecast/**`). Các mục 1–12 ở trên là hướng dẫn
chung cho người làm service2.

### 13.1 Luồng dữ liệu

- Nguồn: Open-Meteo `/v1/forecast` (`client/OpenMeteoForecastClient`, `app.forecast.open-meteo-url`), `forecast_days` =
  `app.forecast.forecast-days` (10), `wind_speed_unit=ms`, `timezone` = `app.forecast.timezone`.
- Nạp theo yêu cầu (`ForecastIngestionServiceImpl.ensureFresh`): request `/hourly`, `/daily`, `/compare-yesterday` của một vùng
  chỉ gọi Open-Meteo khi lượt phát hành mới nhất trong `hourly_forecasts` cũ hơn cửa sổ làm mới của vùng
  (`component/ForecastRefreshPolicy`) **hoặc** thuộc phiên bản bộ chỉ số cũ (`metricsVersion` < `MetricsSchema.CURRENT_VERSION`).
  Lượt mới: tính chỉ số thêm (`component/MetricsDerivation`), upsert lượt mới vào `hourly_forecasts` / `daily_forecasts`
  (kèm `metricsVersion` = 2), lưu `forecast_archive` (tỉnh), **rồi mới** xóa lượt cũ cùng nguồn, làm mới ảnh chụp cache
  (thứ tự và khóa theo vùng: mục 14.4).
- Cache Hazelcast (`forecast-hourly`, `forecast-daily`, `forecast-compare`) lưu JSON của `HourlyForecastSnapshot`,
  `DailyForecastSnapshot`, `CompareSnapshot`; khóa có tiền tố `CacheNames.SNAPSHOT_KEY_PREFIX` (`v2:`). Đổi hình dạng ảnh chụp
  thì tăng tiền tố: bản cũ (do instance cũ ghi) nằm dưới khóa khác nên không bị đọc, tự hết theo TTL. `GeoCache.getJson` vẫn
  bỏ qua JSON không đọc được (không làm hỏng request).
- Nguồn lỗi: trả bản đã lưu kèm `meta.stale = true` (bản cũ hơn `stale-after` / `commune-stale-after` cũng gắn `stale`).

### 13.2 Biến Open-Meteo

| Nhóm | Biến | Số biến |
|---|---|---|
| Giờ (`HOURLY_VARIABLES`) | temperature_2m, apparent_temperature, relative_humidity_2m, dew_point_2m, wet_bulb_temperature_2m, precipitation, rain, showers, snowfall, precipitation_probability, weather_code, is_day, pressure_msl, surface_pressure, cloud_cover, cloud_cover_low / _mid / _high, visibility, wind_speed_10m, wind_direction_10m, wind_gusts_10m, wind_speed_100m, wind_direction_100m, cape, lifted_index, convective_inhibition, freezing_level_height, boundary_layer_height, total_column_integrated_water_vapour, uv_index, uv_index_clear_sky, sunshine_duration, shortwave_radiation, direct_radiation, diffuse_radiation, et0_fao_evapotranspiration, vapour_pressure_deficit, soil_temperature_0cm, soil_moisture_0_to_1cm, soil_moisture_1_to_3cm | 41 |
| Ngày (`DAILY_VARIABLES`) | weather_code, temperature_2m_max / _min / _mean, apparent_temperature_max / _min, sunrise, sunset, daylight_duration, sunshine_duration, uv_index_max, uv_index_clear_sky_max, precipitation_sum, rain_sum, showers_sum, snowfall_sum, precipitation_hours, precipitation_probability_max, wind_speed_10m_max, wind_gusts_10m_max, wind_direction_10m_dominant, shortwave_radiation_sum, et0_fao_evapotranspiration (không lấy relative_humidity_2m_mean: tự tính từ giờ) | 23 |
| Archive (`ARCHIVE_VARIABLES`, quan trắc) | temperature_2m, apparent_temperature, relative_humidity_2m, dew_point_2m, precipitation, rain, showers, weather_code, is_day, pressure_msl, surface_pressure, cloud_cover, cloud_cover_low / _mid / _high, wind_speed_10m, wind_direction_10m, wind_gusts_10m, shortwave_radiation, et0_fao_evapotranspiration | 20 |

Đã thử live (2026-10-07): mọi biến giờ / ngày có số liệu ở Hà Nội và Sa Pa; Archive chấp nhận `visibility`, `uv_index`,
`precipitation_probability` nhưng trả toàn `null` (đơn vị `undefined`) nên đã bỏ khỏi `ARCHIVE_VARIABLES`.

### 13.3 Chỉ số và đơn vị (`model/WeatherMetrics`, `model/DailyMetrics`, tên trường trong Mongo + cache)

Chỉ số thiếu là `null`, không bao giờ thay bằng 0. Xác suất mưa đổi % → 0..1. Thời gian trả ISO-8601 kèm offset (`+07:00`).

| Trường giờ (Mongo `metrics` / API `items[]`) | Nguồn | Đơn vị |
|---|---|---|
| `temp` / `temperature`, `feelsLike`, `dewPoint`, `wetBulb`, `soilTemperature` | temperature_2m, apparent_temperature, dew_point_2m, wet_bulb_temperature_2m, soil_temperature_0cm | °C |
| `humidity`, `cloudCover`, `cloudCoverLow` / `Mid` / `High` | relative_humidity_2m, cloud_cover(_low/_mid/_high) | % |
| `precipitation` / `precipitationMm`, `rain` / `rainMm`, `showers` / `showersMm` | precipitation (tổng), rain (mưa diện rộng, **ĐỔI**: trước trùng precipitation), showers (mưa rào) | mm |
| `snowfall` / `snowfallCm` | snowfall | cm |
| `precipitationProbability` | precipitation_probability | 0..1 |
| `pressure` (**ĐỔI**: mực biển), `surfacePressure` | pressure_msl, surface_pressure | hPa |
| `windSpeed`, `windGusts`, `windSpeed100m` | wind_speed_10m, wind_gusts_10m, wind_speed_100m | m/s |
| `windDirection`, `windDirection100m` | wind_direction_10m / _100m (hướng gió thổi TỪ) | độ |
| `visibility`, `freezingLevelHeight`, `boundaryLayerHeight`, `cloudBase` | visibility, freezing_level_height, boundary_layer_height, tính thêm | m |
| `cape`, `convectiveInhibition` | cape, convective_inhibition | J/kg |
| `liftedIndex` | lifted_index | (không đơn vị) |
| `precipitableWater` | total_column_integrated_water_vapour | mm (= kg/m²) |
| `uvIndex`, `uvIndexClearSky` | uv_index, uv_index_clear_sky | chỉ số |
| `sunshineDuration` | sunshine_duration | s trong giờ |
| `shortwaveRadiation`, `directRadiation`, `diffuseRadiation` | shortwave / direct / diffuse_radiation | W/m² |
| `et0` | et0_fao_evapotranspiration | mm |
| `vapourPressureDeficit` | vapour_pressure_deficit | kPa |
| `soilMoisture`, `soilMoistureDeep` | soil_moisture_0_to_1cm, soil_moisture_1_to_3cm | m³/m³ |
| `weatherCode` (API: `condition`), `isDay` | weather_code, is_day | mã WMO, bool |
| `thunderRisk` | tính thêm (13.4) | `NONE` / `LOW` / `MODERATE` / `HIGH` / `VERY_HIGH` |

Chỉ số ngày (ngày địa phương 00:00–24:00 theo `app.forecast.timezone`):

| Trường ngày | Nguồn | Đơn vị |
|---|---|---|
| `tempMax`, `tempMin`, `tempMean`, `feelsLikeMax`, `feelsLikeMin` | temperature_2m_max / _min / _mean, apparent_temperature_max / _min | °C |
| `sunrise`, `sunset` | sunrise, sunset (Mongo: date; API: ISO `+07:00`) | thời điểm |
| `daylightDuration`, `sunshineDuration` | daylight_duration, sunshine_duration | s |
| `uvIndexMax`, `uvIndexClearSkyMax` | uv_index_max, uv_index_clear_sky_max | chỉ số |
| `precipitationSum`, `rainSum`, `showersSum` / `snowfallSum` | precipitation_sum, rain_sum, showers_sum / snowfall_sum | mm / cm |
| `precipitationHours` | precipitation_hours | h |
| `precipitationProbability` | precipitation_probability_max | 0..1 |
| `windSpeedMax`, `windGustsMax` | wind_speed_10m_max, wind_gusts_10m_max | m/s |
| `windDirectionDominant` | API trả trung bình vector của hướng gió giờ (thiếu giờ: wind_direction_10m_dominant) | độ |
| `shortwaveRadiationSum`, `et0Sum` | shortwave_radiation_sum, et0_fao_evapotranspiration | MJ/m², mm |
| `weatherCode` (API: `condition`) | trạng thái xuất hiện nhiều nhất 06–18 giờ (thiếu giờ: weather_code ngày) | mã WMO |
| `humidityAvg` (**ĐỔI** nguồn), `humidityMin`, `humidityMax` | trung bình / thấp nhất / cao nhất độ ẩm giờ | % |
| `windSpeedAvg` (**SỬA**: trước là gió lớn nhất) | trung bình tốc độ gió giờ | m/s |
| `dewPointMean`, `pressureMean`, `pressureMin` | trung bình điểm sương; trung bình / thấp nhất áp suất mực biển | °C, hPa |
| `cloudCoverMean`, `visibilityMin`, `capeMax` | trung bình mây; tầm nhìn thấp nhất; CAPE lớn nhất | %, m, J/kg |
| `thunderRisk` | mức cao nhất trong các giờ của ngày | như giờ |
| `moonPhase`, `moonIllumination`, `moonPhaseKey` (API: `moon { phase, illumination, key }`) | `util/AstronomyUtils` lúc 12:00 địa phương | 0..1, 0..1, enum |
| `confidence` | chưa có nguồn | null |

### 13.4 Chỉ số tính thêm

- `cloudBase` (m) = 125 × (nhiệt độ − điểm sương), không âm (`util/MeteoUtils`).
- `thunderRisk` (`component/ThunderRiskRules`, ngưỡng `app.forecast.thunder.*`): mức cơ sở theo CAPE (< 300 `NONE`, ≥ 300 `LOW`,
  ≥ 1000 `MODERATE`, ≥ 2500 `HIGH`, ≥ 3500 `VERY_HIGH`); lifted index ≤ −2 nâng 1 mức, ≤ −6 nâng 2 mức (tối đa `VERY_HIGH`);
  xác suất mưa < 0,2 thì tối đa `LOW`; mã WMO 95 ít nhất `HIGH`, 96 / 99 (dông kèm mưa đá) là `VERY_HIGH`. Thiếu CAPE và mã
  không phải dông → `null`. Quan trắc (Archive không có CAPE) chỉ có `thunderRisk` khi mã là dông.
- Mặt Trăng (`util/AstronomyUtils`): công thức rút gọn của Meeus (kinh độ hoàng đạo Mặt Trăng / Mặt Trời), sai số dưới 1 giờ
  so với bảng pha 2026. `phase` 0..1 (0 trăng mới, 0,25 thượng huyền, 0,5 trăng tròn, 0,75 hạ huyền), `illumination` = tỉ lệ
  đĩa sáng. `key`: `NEW` / `FIRST_QUARTER` / `FULL` / `LAST_QUARTER` chỉ gán cho ngày chứa đúng thời điểm của pha chính, các
  ngày khác là `WAXING_CRESCENT` / `WAXING_GIBBOUS` / `WANING_GIBBOUS` / `WANING_CRESCENT`.

### 13.5 API

| Endpoint | Trả |
|---|---|
| `GET /api/v1/forecast/hourly?locationId=&date=&hours=` | `{ locationId, timezone, generatedAt, modelVersionId, source, items: [ ... ], meta }`. Mỗi `items[]`: `time, temperature, feelsLike, humidity, precipitationMm, precipitationProbability, cloudCover, windSpeed, windDirection, pressure, uvIndex, visibility, condition { code, description, icon }, isCurrent, isDay, dewPoint, wetBulb, rainMm, showersMm, snowfallCm, surfacePressure, cloudCoverLow, cloudCoverMid, cloudCoverHigh, cloudBase, windGusts, windSpeed100m, windDirection100m, cape, liftedIndex, convectiveInhibition, thunderRisk, freezingLevelHeight, boundaryLayerHeight, precipitableWater, uvIndexClearSky, sunshineDuration, shortwaveRadiation, directRadiation, diffuseRadiation, et0, vapourPressureDeficit, soilTemperature, soilMoisture, soilMoistureDeep` |
| `GET /api/v1/forecast/daily?locationId=&days=7\|10` | `{ locationId, generatedAt, modelVersionId, source, items: [ ... ], meta }`. Mỗi `items[]`: `date, condition, tempMax, tempMin, precipitationProbability, humidityAvg, windSpeedAvg, windDirectionDominant, confidence, tempMean, feelsLikeMax, feelsLikeMin, precipitationSum, rainSum, showersSum, snowfallSum, precipitationHours, windSpeedMax, windGustsMax, uvIndexMax, uvIndexClearSkyMax, sunrise, sunset, daylightDuration, sunshineDuration, shortwaveRadiationSum, et0Sum, humidityMin, humidityMax, dewPointMean, pressureMean, pressureMin, cloudCoverMean, visibilityMin, capeMax, thunderRisk, moon { phase, illumination, key }` |
| `GET /api/v1/forecast/compare-yesterday?locationId=` | Như cũ: `metrics[]` gồm `TEMP_AVG, TEMP_MAX, TEMP_MIN, HUMIDITY_AVG, PRECIP_TOTAL, WIND_SPEED_AVG, PRESSURE_AVG`; `PRESSURE_AVG` là áp suất mực biển ở cả hai phía. Quan trắc / dự báo thuộc phiên bản 1 (áp suất mặt đất) không được dùng cho `PRESSURE_AVG` (giá trị phía đó `null`) |
| `GET /api/v1/forecast/history/hourly?locationId=&from=&to=` | Lịch sử thời tiết theo giờ (quan trắc), **cùng định dạng `/hourly`** (`source = OPEN_METEO_ARCHIVE`, `isCurrent` luôn false, không có xác suất mưa / UV / tầm nhìn). Mặc định cả ngày hôm qua; tối đa 7 ngày |
| `GET /api/v1/forecast/history/daily?locationId=&from=&to=` | Lịch sử theo ngày tổng hợp từ quan trắc giờ (`MetricsDerivation.observedDaily`), **cùng định dạng `/daily`** (không có xác suất mưa, UV, mặt trời mọc / lặn). Mặc định 7 ngày kết thúc hôm qua; tối đa 31 ngày; ngày thiếu quan trắc bị bỏ qua |

Lịch sử (`service/WeatherHistoryService`): công khai (khách gọi được, dùng cho web và app mobile); chỉ đọc
`observed_weather_history`, không gọi Open-Meteo. `from` / `to` dạng `yyyy-MM-dd` theo giờ VN, `to` ≤ hôm nay; chỉ truyền một
đầu thì lấy số ngày mặc định từ đầu đó. Quan trắc chỉ có cho **tỉnh**: xã / phường dùng quan trắc tỉnh cha.
`meta.warnings`: `NO_DATA` (không có quan trắc), `HISTORY_PARTIAL` (thiếu một số ngày / giờ), `PARENT_REGION_OBSERVATION`
(dùng tỉnh cha). Lỗi 400: `forecast.location.required`, `forecast.date.invalid`, `forecast.history.range.invalid`
(`from` > `to` hoặc `to` sau hôm nay), `forecast.history.range.tooLarge`; 404 `forecast.location.notFound`. Bản ghi phiên bản 1
trả `pressure = null`. Dữ liệu có từ ngày hệ thống bắt đầu nạp quan trắc (service2 nạp bù tối đa 30 ngày khi chạy lại).

Tương thích ngược: giữ nguyên tên + ý nghĩa các trường cũ, trừ `pressure` (nay là mực biển) và `windSpeedAvg` / `humidityAvg`
(nay là trung bình giờ). service1 (`ForecastServiceClient`) đọc thêm `dewPoint`, `thunderRisk`, `cape`, `snowfallCm`, `windGusts`.

### 13.6 Phiên bản bộ chỉ số (`constant/MetricsSchema`)

Document của `hourly_forecasts`, `daily_forecasts`, `observed_weather_history` có `metricsVersion` (thiếu = 1: 15 chỉ số,
`pressure` là áp suất mặt đất). Phiên bản hiện hành 2. Dự báo phiên bản cũ bị nạp lại ở request đầu tiên sau khi triển khai
(dù còn trong cửa sổ làm mới); quan trắc được ghi đè ở lượt job kế tiếp.

### 13.7 Job quan trắc

`ObservationScheduler` (`app.forecast.observation-cron` = `0 20 */6 * * *`: 00:20, 06:20, 12:20, 18:20 giờ VN;
`observation-slot` = 6h, khóa `job_locks` tên `forecast-observation`): với 34 tỉnh (tâm tỉnh) gọi Archive cho
`observation-backfill-days` (2) ngày trước tới hết hôm nay, **ghi đè** các giờ đã lưu trong `observed_weather_history`
(`ObservedWeatherHistoryRepositoryCustom.replaceHourly`: một bulk có thứ tự xóa đúng các mốc rồi chèn; time-series không có
upsert, MongoDB ≥ 7 cho phép xóa theo trường thời gian). Mốc Archive chưa có số liệu (mọi chỉ số cốt lõi null) không ghi đè
bản đã lưu. Archive trả cả giờ còn lại của hôm nay (số liệu mô hình), các lượt sau sẽ hiệu chỉnh. Bản ghi mới mang
`meta.sourceCode = OPEN_METEO_ARCHIVE` (bản cũ mang `OPEN_METEO` vẫn được đọc, bị ghi đè dần); mỗi lượt ghi một bản
`raw_weather_ingestions` và cập nhật trạng thái nguồn; nguồn `INACTIVE` thì lượt theo lịch bị bỏ qua (mục 14.3).

### 13.8 Tham số (`AppProperties.Forecast`, `app.forecast.*`, cả hai yml)

| Khóa | Mặc định | Ý nghĩa |
|---|---|---|
| `forecast-days` | 10 | `forecast_days` gửi Open-Meteo |
| `refresh-window` / `stale-after` | 180m / 270m | Tỉnh (mã 2 chữ số): khoảng tối thiểu giữa hai lượt gọi / quá hạn thì `meta.stale` |
| `commune-refresh-window` / `commune-stale-after` | 360m / 420m | Xã, phường (mã 5 chữ số) |
| `observation-cron` / `observation-slot` | `0 20 */6 * * *` / 6h | Job quan trắc; slot phải bằng chu kỳ cron |
| `observation-backfill-days` | 2 | Số ngày trước hôm nay được nạp lại / ghi đè |
| `thunder.cape-low` / `cape-moderate` / `cape-high` / `cape-very-high` | 300 / 1000 / 2500 / 3500 | Ngưỡng CAPE (J/kg) |
| `thunder.raise-one-lifted-index` / `raise-two-lifted-index` | −2 / −6 | Lifted index nâng 1 / 2 mức |
| `thunder.low-precipitation-probability` | 0.2 | Xác suất mưa (0..1) dưới mức này thì tối đa `LOW` |
| `hourly-cache-ttl` / `daily-cache-ttl` / `compare-cache-ttl` | 15m / 45m / 30m | TTL ảnh chụp trên Hazelcast |
| `history-default-days` / `history-max-days` / `history-hourly-max-days` | 7 / 31 / 7 | Lịch sử thời tiết: số ngày mặc định, tối đa (daily), tối đa (hourly) |

### 13.9 Hạn mức Open-Meteo của service2

Gói miễn phí: 10.000 lượt/ngày; một lượt = 1 điểm × tối đa 10 biến × tối đa 14 ngày, vượt thì tính phân số (theo số biến).

| Việc | Cách tính | Lượt/ngày |
|---|---|---|
| Dự báo 34 tỉnh | 1 lượt nạp = (41 + 23) / 10 = 6,4 lượt; service1 đọc `/hourly` của cả 34 tỉnh mỗi giờ nên mỗi tỉnh nạp lại tối đa 24 h / 180m = 8 lần | ≤ 34 × 8 × 6,4 ≈ **1.741** |
| Dự báo xã / phường (chỉ khi có người xem) | ≤ 24 h / 360m = 4 lần × 6,4 = 25,6 lượt cho mỗi xã được xem trong ngày | 25,6 × N (N = 30 xã ≈ **768**) |
| Quan trắc 34 tỉnh | 20 biến, 3 ngày → 2 lượt / tỉnh / lần chạy, 4 lần / ngày | 34 × 2 × 4 = **272** |
| Tổng service2 | | ≈ 2.013 + 25,6 × N (N = 30 → ≈ 2.781) |

Thiếu hạn mức thì tăng `commune-refresh-window` trước (xã chỉ có người xem lẻ tẻ), sau đó `refresh-window`.

---

## 14. Job nội bộ, dữ liệu huấn luyện AI & nhật ký thu thập

### 14.1 Job đồng bộ nội bộ `/internal/jobs` (chỉ ADMIN)

Gọi service-to-service (simulation-service, nút "Đồng bộ ngay" của trang Dữ liệu & AI) qua Eureka `lb://SERVICE2`, kèm
`Authorization: Bearer <access token ADMIN>`. api-gateway **không** định tuyến `/internal/**`. Lớp:
`controller/InternalJobController` → `service/JobTriggerService` → `service/impl/JobTriggerServiceImpl`.

| Endpoint | Trả |
|---|---|
| `GET /internal/jobs` | 200 `ApiResponse<[{sourceCode, jobName, cron}]>` = `[{"sourceCode": "OPEN_METEO_ARCHIVE", "jobName": "forecast-observation", "cron": "0 20 */6 * * *"}]` |
| `POST /internal/jobs/{sourceCode}/run` | 202 `ApiResponse<{sourceCode, started}>`. `started=true`: đã xếp lượt chạy bất đồng bộ (executor `config/AsyncConfig`, `app.jobs.executor.*`). `started=false`: nguồn đã được chạy thủ công trong `app.jobs.manual-cooldown` (2m) trên bất kỳ instance nào (khóa `job_locks` `forecast-observation:MANUAL:<mốc>`) hoặc hàng đợi đầy; không xếp thêm |

- Nguồn không do service2 đồng bộ (vd. `OPEN_METEO`, của service1) → 404 `job.source.unknown`
  ("Không có job đồng bộ cho nguồn dữ liệu {0}" / "No sync job for data source {0}").
- Thiếu / sai token → 401 `error.unauthorized`; token hết hạn → 403 `auth.token.expired`; không phải ADMIN → 401
  `error.forbidden`.
- Chạy thủ công được cả khi nguồn đang `INACTIVE` (quản trị viên chủ động yêu cầu) và cả khi
  `app.forecast.observation-enabled=false`; trạng thái `INACTIVE` được giữ nguyên (chỉ cập nhật `lastSyncAt`). Lượt thủ công
  và lượt theo lịch không chạy chồng nhau trong một instance.

### 14.2 `forecast_archive`: dữ liệu dự báo cho huấn luyện AI

Mỗi lượt nạp Open-Meteo thành công của một **tỉnh** (mã 2 chữ số; xã / phường không lưu) ghi một document, **trước** khi lượt
cũ bị xóa khỏi `hourly_forecasts` (`service/ForecastArchiveService` → `mapper/ForecastArchiveMapper` →
`repository/ForecastArchiveRepository.upsert`, upsert idempotent theo `(regionCode, issuedAt)`). Lỗi ghi archive chỉ log WARN,
không làm hỏng lượt nạp.

```json
{ "regionCode": "01", "issuedAt": "2026-10-20T03:15:07.123Z", "sourceType": "EXTERNAL_API", "sourceCode": "OPEN_METEO",
  "startTime": "2026-10-20T03:00:00Z", "stepHours": 1, "leadHours": 72,
  "series": { "temp": [..72], "humidity": [..], "precipitation": [..], "windSpeed": [..], "pressure": [..], "cloudCover": [..],
              "dewPoint": [..], "windDirection": [..], "windGusts": [..], "weatherCode": [..] },
  "metricsVersion": 2, "createdAt": "2026-10-20T03:15:08Z" }
```

- `series.<chỉ số>[i]` = giá trị tại `startTime + i` giờ; `startTime` = `issuedAt` làm tròn xuống giờ (thời hạn dự báo 0);
  `leadHours` = min(`app.forecast.archive.max-lead-hours` (72), số giờ dự báo còn lại); giờ thiếu → `null`.
- Đơn vị giống hệt `hourly_forecasts.metrics` (mục 13.3): °C, %, mm, **m/s**, hPa (mực biển), độ, mã WMO.
- Index: `ux_archive_region_issue` (`regionCode 1, issuedAt 1`, unique), `ix_archive_region_start` (`regionCode 1,
  startTime 1`). Giữ vĩnh viễn; chỉ khi đặt `app.forecast.archive.retention` (> 0) mới có TTL `ttl_archive_created` theo
  `createdAt`; bỏ cấu hình thì index TTL bị xóa ở lần khởi động sau.
- Dung lượng ước tính: 34 tỉnh × tối đa 8 lượt/ngày × ~8 KB ≈ 2 MB/ngày ≈ 0,8 GB/năm (thực tế ít hơn vì tỉnh chỉ nạp lại khi
  có người xem / service1 đọc).

### 14.3 Nhật ký thu thập (`raw_weather_ingestions`) và trạng thái nguồn (`weather_data_sources`)

Cùng hình dạng với bản ghi của service1 (`component/IngestionRecorder`); `regionCode`, `dataPath`, `errorMessage` luôn có
(kể cả `null`); lỗi ghi nhật ký chỉ log.

| Nguồn | Khi nào | Bản ghi |
|---|---|---|
| `OPEN_METEO_ARCHIVE` (job quan trắc) | Mỗi lượt chạy (theo lịch hoặc thủ công) một bản | `dataType: "TABLE"`, `collectedAt` = lúc bắt đầu, `status` `PROCESSED` / `FAILED` (mọi tỉnh lỗi hoặc không đọc được danh sách tỉnh), `dataPath` vd. `observed_weather_history HOURLY 34 tỉnh, 2026-10-17T17Z..2026-10-20T17Z`, `errorMessage` = lỗi gần nhất (≤ 500 ký tự), `content: {job: "forecast-observation", service: "service2", durationMs, summary: {provinces, succeeded, failed, skipped, hoursWritten}}` |
| `OPEN_METEO` (nạp dự báo theo yêu cầu) | Gộp theo cửa sổ `app.forecast.ingestion-flush-interval` (15m), cửa sổ không có lượt nạp thì bỏ qua, tắt service thì ghi nốt | `dataType: "JSON"`, `collectedAt` = đầu cửa sổ, `status` `FAILED` chỉ khi mọi lượt trong cửa sổ đều lỗi, `errorMessage` = lỗi gần nhất, `content: {job: "forecast-refresh", service: "service2", durationMs (cộng dồn), summary: {refreshes, failures, regions, archived}}` |

Trạng thái nguồn `OPEN_METEO_ARCHIVE` (service2 chỉ quản lý bản ghi này; `OPEN_METEO` do service1 quản lý): sau mỗi lượt quan
trắc thành công → `ACTIVE` + `lastSyncAt`, lỗi → `ERROR`; **không bao giờ ghi đè `INACTIVE`** (cập nhật có điều kiện
`status != INACTIVE`; nguồn `INACTIVE` chỉ được cập nhật `lastSyncAt`). Chưa có bản ghi thì tạo với `name` "Open-Meteo
Historical (ERA5)", `type` `EXTERNAL_API`, `connectionMethod` `REST`, `endpointUrl` = `app.forecast.archive-url`,
`coverageArea` "Toàn cầu". Nguồn `INACTIVE` → lượt theo lịch bị bỏ qua (log INFO, không giành khóa, không ghi gì).

### 14.4 Nạp dự báo an toàn khi đọc đồng thời

- Khóa theo vùng trong một instance (`component/RegionLocks`, `app.forecast.refresh-lock-stripes` khóa): request cùng vùng
  chờ nhau, request vào sau kiểm tra lại và dùng luôn lượt vừa nạp (không gọi Open-Meteo trùng). Giữa các instance không khóa:
  upsert theo khóa unique nên lượt trùng hiếm hoi vẫn đúng.
- Thứ tự ghi: upsert lượt mới → `forecast_archive` → xóa lượt cũ (`issuedAt` < lượt mới; `issuedAt` cắt tới mili giây như
  MongoDB lưu) → dựng lại ảnh chụp. Người đọc lấy lượt mới nhất cho mỗi mốc nên không bao giờ thấy cửa sổ rỗng. Lượt mới bị
  validator từ chối một phần thì giữ lượt cũ.
- Ảnh chụp (`ForecastSnapshotServiceImpl`) chỉ đọc `sourceType = EXTERNAL_API`, `sourceCode = OPEN_METEO`: dự báo của nguồn
  khác (model AI sau này) không bị trộn / gắn nhầm nhãn `source = OPEN_METEO`.
- Vùng thiếu `centroid`: không gọi Open-Meteo (không dùng toạ độ giả 0, 0); trả dữ liệu đã có, không có thì `items` rỗng kèm
  `meta.warnings = ["NO_DATA"]` (đối chiếu: `available = false`, `NO_COMPARISON_DATA`).
- `compare-yesterday`: chỉ ghi cache khi dựng mới (trúng cache không ghi lại nên TTL không bị kéo dài mãi).

### 14.5 Rate limit sau proxy

IP client = địa chỉ kết nối (`remoteAddr`). Chỉ khi kết nối đến từ proxy tin cậy (`app.security.rate-limit.trusted-proxies`,
mặc định `127.0.0.1`, `::1`, `0:0:0:0:0:0:0:1`: api-gateway chạy cùng máy) mới lấy hop **cuối** của `X-Forwarded-For` (địa
chỉ proxy đó nhìn thấy; các hop phía trước do client tự gửi nên không tin). Gateway chạy ở máy khác: thêm địa chỉ của nó vào
danh sách. Bộ đếm theo IP nằm trong bảng LRU có giới hạn (`max-clients`) và bỏ IP rảnh quá `client-idle-ttl`
(`util/ClientIpUtils`, `security/RateLimitFilter`).

### 14.6 Lịch sử tìm kiếm (UC2.2)

`POST /api/v1/locations/recent` nhận thêm `query` (tùy chọn, ≤ 100 ký tự, lỗi 400 `location.recent.query.long`): từ khóa
người dùng gõ được lưu riêng ở `user_search_histories.query`, địa điểm đã chọn ở `regionCode` + `placeName`. Body cũ chỉ có
`locationId` vẫn hợp lệ: giữ từ khóa đã lưu, mục mới lấy tên địa điểm làm `query` (validator yêu cầu không rỗng).
`GET /recent` trả thêm `query` ở mỗi mục và tra tên địa điểm bằng một truy vấn (không N+1).

### 14.7 Tham số mới (cả hai yml, mặc định = `config/AppProperties`)

| Khóa | Mặc định | Ý nghĩa |
|---|---|---|
| `app.forecast.archive.enabled` | `true` (`FORECAST_ARCHIVE_ENABLED`) | Ghi `forecast_archive` |
| `app.forecast.archive.max-lead-hours` | 72 | Số giờ tối đa mỗi chuỗi |
| `app.forecast.archive.retention` | `0s` (`FORECAST_ARCHIVE_RETENTION`) | > 0: TTL `ttl_archive_created`; 0 = giữ vĩnh viễn |
| `app.forecast.ingestion-flush-interval` | 15m | Chu kỳ ghi một bản nhật ký nạp dự báo |
| `app.forecast.refresh-lock-stripes` | 64 | Số khóa theo vùng |
| `app.jobs.manual-cooldown` | 2m | Cooldown chạy thủ công mỗi nguồn (mọi instance) |
| `app.jobs.executor.core-size` / `max-size` / `queue-capacity` | 1 / 2 / 4 | Executor job thủ công |
| `app.security.rate-limit.trusted-proxies` | `127.0.0.1`, `::1`, `0:0:0:0:0:0:0:1` | Proxy được tin `X-Forwarded-For` |
| `app.security.rate-limit.max-clients` / `client-idle-ttl` | 10000 / 5m | Giới hạn bảng bộ đếm theo IP |
| `app.mongo.search-history-ttl` | 180d | TTL `user_search_histories` (`ttl_search`; đổi thì chỉnh index bằng collMod) |
| `app.mongo.job-lock-ttl` | 2d | TTL `job_locks` (`ttl_job_locks`, dùng chung với service1: chỉ tạo khi chưa có, không chỉnh) |
