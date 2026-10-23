# hazelcast-service

Chạy **embedded Hazelcast member** (5.3.x, do Spring Boot 3.2.4 quản lý) của cụm `weather-twin`
và cung cấp API giám sát/quản trị cache. Các service khác (service1, service2, ...) **không** nhúng member
mà kết nối vào cụm dưới dạng **Hazelcast client**.

## Cấu hình member

| Thành phần | Giá trị |
|---|---|
| Cluster name | `weather-twin` (env `HZ_CLUSTER_NAME`) |
| Port | `5701`, auto-increment tới `5703` (env `HZ_PORT`) |
| Join | TCP-IP, member list từ env `HZ_MEMBERS` (mặc định `127.0.0.1`, nhiều member: `10.0.0.5,10.0.0.6`). Multicast tắt. |
| Địa chỉ quảng bá | env `HZ_PUBLIC_ADDRESS` (tùy chọn, dùng khi máy có nhiều card mạng / VPN / Docker) |
| Khác | Jet tắt, phone-home tắt, log qua slf4j, shutdown GRACEFUL, health monitor SILENT, statistics bật |

- `src/main/resources/hazelcast.yaml`: map config + properties (khai báo tĩnh).
- `HazelcastMemberConfig`: nạp file trên rồi ghi đè cluster-name / port / member-list / instance-name từ
  `weather.hazelcast.*` (config-service map sang env `HZ_*`). YAML của Hazelcast chỉ thay `${}` bằng
  system property nên phần phụ thuộc môi trường được xử lý bằng Java.
- `HZ_CLUSTER_NAME`, `HZ_MEMBERS`, `HZ_PORT` cũng là địa chỉ cụm mà Hazelcast client của service1 dùng
  (`app.cache.cluster.*`, xem mục "Kết nối từ service khác"), nên đổi một lần cho cả member lẫn client.

### Map

| Map | TTL | Eviction | Gợi ý key |
|---|---|---|---|
| `weather-current` | 900s | - | `regionCode` |
| `forecast-hourly` | 1800s | - | `regionCode` |
| `map-search` | 3600s | LFU, 10000 entry/member | query đã chuẩn hóa |
| `geocode-reverse` | 86400s | LFU, 20000 entry/member | `"lat,lon"` làm tròn |
| `boundaries` | không | max-idle 86400s | mã đơn vị hành chính |
| `rate-limit` | 60s | - | `userId` / IP |
| `default` | không | LRU, 50000 entry/member | map khác |

Quy ước: **key là String**, value nên là String JSON hoặc kiểu tuần tự hóa được bởi mọi service dùng chung map.
Member không giải tuần tự value (API quản trị không đọc value), nên member không cần có class DTO của service khác.

## API (qua gateway: `/api/v1/cache/**` -> `HAZELCAST-SERVICE`, port trực tiếp 8083)

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/v1/cache/health` | public - trạng thái cụm, số member, danh sách member |
| GET | `/api/v1/cache/maps` | ADMIN - size, TTL, eviction, hits, gets/puts, memory cost |
| DELETE | `/api/v1/cache/maps/{name}` | ADMIN - xóa toàn bộ map |
| DELETE | `/api/v1/cache/maps/{name}/{key}` | ADMIN - xóa một key |

Quyền ADMIN lấy từ access token (`Authorization: Bearer ...`, service tự giải mã bằng `security-common`, cùng `JWT_SECRET` /
issuer với authen-service); header `X-User-Id` / `X-User-Roles` do client gửi bị bỏ qua. Lỗi dạng `ApiResponse`: thiếu / sai
token -> 401 `error.unauthorized`, token hết hạn -> 403 `auth.token.expired`, không phải ADMIN -> 401 `error.forbidden`.
`/api/v1/cache/health` và actuator public (gateway cũng để `/api/v1/cache/health` trong `public-paths`).
Actuator: `/actuator/health` có component `hazelcast`.

## Chạy

```bash
# Cần config-service (8888) và service-registry (8761) chạy trước
mvn -pl hazelcast-service spring-boot:run

# Chạy độc lập không cần config-service / eureka
java -jar hazelcast-service/target/hazelcast-service-1.0.0.jar \
  --spring.cloud.config.enabled=false --spring.config.import= \
  --eureka.client.enabled=false --server.port=8083 \
  --management.endpoint.health.show-details=always
```

JVM: các cờ `--add-opens` cho JDK 17+ đã khai báo trong manifest jar, surefire và `spring-boot:run`.
Dev dùng `-Xms256m -Xmx512m` là đủ. Mở firewall TCP 5701-5703.

## Kết nối từ service khác (ví dụ service1)

1. Dependency (Spring Boot quản lý version). `hazelcast-spring` kéo theo jar `hazelcast` (chứa luôn client)
   và cung cấp `HazelcastCacheManager` cho `@Cacheable`; chỉ dùng `IMap` trực tiếp thì `com.hazelcast:hazelcast` là đủ:

   ```xml
   <dependency>
       <groupId>com.hazelcast</groupId>
       <artifactId>hazelcast-spring</artifactId>
   </dependency>
   <dependency>
       <groupId>org.springframework.boot</groupId>
       <artifactId>spring-boot-starter-cache</artifactId>
   </dependency>
   ```

2. Copy `hazelcast-service/src/main/resources/hazelcast-client-example.yaml` thành
   `service1/src/main/resources/hazelcast-client.yaml`, đổi `instance-name`. File này bật
   `async-start: true` + `reconnect-mode: ASYNC` + retry có backoff, `cluster-connect-timeout-millis: -1`,
   nên service1 vẫn khởi động khi hazelcast-service đang tắt và tự kết nối lại sau.

3. Trong config của service (config-service):

   ```yaml
   spring:
     hazelcast:
       config: classpath:hazelcast-client.yaml
   ```

   Spring Boot thấy file bắt đầu bằng `hazelcast-client:` sẽ tạo client `HazelcastInstance`.
   Tên cache trong `@Cacheable("weather-current")` chính là tên map, nên TTL/eviction lấy theo cấu hình ở member.

   Cần đọc env `HZ_CLUSTER_NAME` / `HZ_MEMBERS` / `HZ_PORT` thì làm như service1: không khai báo
   `spring.hazelcast.config` mà tạo bean `ClientConfig` nạp `hazelcast-client.yaml` rồi ghi đè cluster-name và
   địa chỉ member từ properties (`service1/.../config/HazelcastClientConfig`, `app.cache.cluster.*`). Spring Boot thấy
   bean `ClientConfig` sẽ tạo client từ bean đó.

4. Không để lỗi cache làm hỏng request: khi client chưa kết nối, thao tác sẽ ném
   `HazelcastClientOfflineException`. Có hai chỗ phải chặn:
   - `CacheErrorHandler` chỉ bọc get/put/evict/clear;
   - `HazelcastCacheManager.getCache()` gọi `getMap()` và **cũng ném lỗi này** (đã kiểm chứng với 5.3.6),
     lỗi đó nằm ngoài `CacheErrorHandler` nên phải tự bọc `CacheManager` và trả `NoOpCache` (không lưu lại,
     lần sau sẽ thử lại khi cụm đã lên).

   ```java
   @Slf4j
   @Configuration
   @EnableCaching
   public class CacheConfig implements CachingConfigurer {

       private final HazelcastInstance hazelcast;

       public CacheConfig(HazelcastInstance hazelcast) {
           this.hazelcast = hazelcast;
       }

       @Bean
       @Override
       public CacheManager cacheManager() {
           HazelcastCacheManager delegate = new HazelcastCacheManager(hazelcast);
           return new CacheManager() {
               @Override
               public Cache getCache(String name) {
                   try {
                       return delegate.getCache(name);
                   } catch (RuntimeException e) {
                       log.warn("Cache {} chưa sẵn sàng: {}", name, e.getMessage());
                       return new NoOpCache(name);
                   }
               }

               @Override
               public Collection<String> getCacheNames() {
                   try {
                       return delegate.getCacheNames();
                   } catch (RuntimeException e) {
                       return List.of();
                   }
               }
           };
       }

       @Override
       public CacheErrorHandler errorHandler() {
           return new CacheErrorHandler() {
               public void handleCacheGetError(RuntimeException e, Cache c, Object k) {
                   log.warn("Cache get lỗi [{}:{}]: {}", c.getName(), k, e.getMessage());
               }
               public void handleCachePutError(RuntimeException e, Cache c, Object k, Object v) {
                   log.warn("Cache put lỗi [{}:{}]: {}", c.getName(), k, e.getMessage());
               }
               public void handleCacheEvictError(RuntimeException e, Cache c, Object k) {
                   log.warn("Cache evict lỗi [{}:{}]: {}", c.getName(), k, e.getMessage());
               }
               public void handleCacheClearError(RuntimeException e, Cache c) {
                   log.warn("Cache clear lỗi [{}]: {}", c.getName(), e.getMessage());
               }
           };
       }
   }
   ```

   Khi đã khai báo bean `CacheManager` riêng thì không cần `spring.cache.type`.

   Nếu dùng `IMap` trực tiếp (không qua `@Cacheable`, như `cache/GeoCache` của service1), bọc lời gọi trong try/catch
   `RuntimeException` và coi như cache miss. Với `async-start`, ngay cả `hazelcastInstance.getMap(...)`
   cũng ném `HazelcastClientOfflineException` khi chưa kết nối, nên lấy map ngay lúc dùng
   (không giữ proxy trong `@PostConstruct` / constructor).

5. Value lưu vào cache phải tuần tự hóa được (`Serializable` hoặc lưu String JSON). Record Java
   `implements Serializable` là đủ khi chỉ service đó đọc lại.
