# Tài liệu BA cho Backend – Module 2: Dự báo thời tiết theo vị trí cụ thể

**Dự án:** Digital Twin – Dự báo & mô phỏng thời tiết Việt Nam bằng AI đa mô thức **Đối tượng đọc:** Backend (Java Spring Boot) | **Nguồn nghiệp vụ:** Đặc tả M2.1–M2.5 (Báo cáo tiến độ nghiệp vụ)

| Mã | Use case | Actor | Quyền truy cập BE |
| --- | --- | --- | --- |
| UC2.1 | Xác định vị trí dự báo (GPS/thủ công) | User, Researcher, Admin | Public (xem Câu hỏi mở #1) |
| UC2.2 | Tra cứu dự báo theo địa điểm (tìm kiếm) | Tất cả | Public; lịch sử tìm kiếm cần đăng nhập |
| UC2.3 | Xem dự báo theo giờ trong ngày | Tất cả | Public |
| UC2.4 | Xem dự báo 7–10 ngày tới | Tất cả | Public |
| UC2.5 | Đối chiếu dữ liệu với ngày trước đó | Tất cả | Public |

---

## 1. Quy ước chung

**Định danh vị trí.** Mọi API dự báo nhận `locationId` = `administrative_boundaries.id` (bảng tự tham chiếu, tối đa cấp phường/xã). Không dùng tọa độ thô cho UC2.3–2.5. Tọa độ chỉ dùng ở UC2.1 để *resolve* ra `locationId`.

**Ngữ cảnh "vị trí đang xem".** BE giữ **stateless**: FE giữ `locationId` đang xem và gửi kèm mỗi request. BE chỉ lưu bền vị trí mặc định (`user_preferences.default_location_id`, thuộc M6.4) và lịch sử tìm kiếm.

**Đơn vị & thời gian.**

- BE luôn trả dữ liệu ở đơn vị chuẩn: °C, %, hPa, m/s, mm, m (tầm nhìn), độ (hướng gió 0–360). FE quy đổi theo tùy chọn M6.4. Không quy đổi ở BE.
- Thời gian trả ISO-8601 kèm offset (`2026-10-05T14:00:00+07:00`); lưu DB UTC; ranh giới "ngày" tính theo múi giờ `Asia/Ho_Chi_Minh`, đọc từ config (không hardcode).
- Chỉ số thiếu → `null`, **tuyệt đối không thay bằng 0** (VD: UV ban đêm = `null`).

**Response envelope.**

```json
{ "success": true, "data": {}, "meta": {}, "error": null }
{ "success": false, "data": null, "error": { "code": "LOCATION_NOT_FOUND", "message": "..." } }
```

**Mã lỗi dùng chung.**

| HTTP | code | Khi nào |
| --- | --- | --- |
| 400 | `INVALID_PARAMETER` | Tham số sai kiểu/thiếu/ngoài khoảng cho phép |
| 404 | `LOCATION_NOT_FOUND` | `locationId` không tồn tại |
| 422 | `OUT_OF_SUPPORTED_AREA` | Tọa độ ngoài lãnh thổ VN |
| 200 | `NO_DATA` (trong `meta.warnings`) | Địa điểm hợp lệ nhưng chưa có dữ liệu – **không** trả lỗi 5xx |
| 429 | `RATE_LIMITED` | Vượt giới hạn gọi (guest) |
| 502/504 | `UPSTREAM_ERROR` / `UPSTREAM_TIMEOUT` | Nguồn dữ liệu (OpenWeather/AI) lỗi |

**Nguồn dữ liệu dự báo (đề xuất).** Giai đoạn đầu: BE đọc cache/DB trước, miss thì gọi OpenWeather rồi ghi lại. Khi pipeline AI sẵn sàng: BE đọc từ bảng `hourly_forecasts` / `daily_forecasts` do pipeline ghi. Mỗi bản ghi lưu `model_version_id` (FK `ai_model_versions`) và `source` để truy vết (M5.4).

---

## 2. UC2.1 – Xác định vị trí dự báo

**Mục tiêu BE:** chuẩn hóa GPS/lựa chọn thủ công thành một `locationId` cấp phường/xã.

### API

| Method | Endpoint | Auth | Mô tả |
| --- | --- | --- | --- |
| GET | `/api/v1/locations/current` | Tùy chọn | Trả vị trí mặc định của user (nếu đã đăng nhập và có), ngược lại `204 No Content` để FE xin quyền GPS |
| GET | `/api/v1/locations/resolve?lat=&lon=` | Public | Chuyển tọa độ → phường/xã gần nhất |
| GET | `/api/v1/locations/{id}` | Public | Chi tiết 1 địa điểm (dùng khi chọn thủ công trên bản đồ/tìm kiếm) |

### Luồng xử lý `resolve`

1. Validate `lat ∈ [-90,90]`, `lon ∈ [-180,180]`; sai → `400`.
2. Kiểm tra nằm trong phạm vi VN (bounding box nhanh, sau đó point-in-polygon trên geometry cấp quốc gia). Ngoài → `422 OUT_OF_SUPPORTED_AREA`, message: *"Hệ thống hiện chỉ hỗ trợ dự báo trong phạm vi Việt Nam"*.
3. Tìm phường/xã chứa điểm: `ST_Contains(geom, point)` (PostGIS). Không trùng polygon nào (điểm sát biên/biển) → lấy phường gần nhất theo `ST_Distance`, trong ngưỡng cấu hình (VD 5 km); vượt ngưỡng → `404 LOCATION_NOT_FOUND`.
4. Trả `locationId` cùng tên đầy đủ và `source = GPS`.
5. Reverse-geocoding của OpenWeather chỉ dùng làm phương án dự phòng lấy tên; **nguồn chân lý là bảng `administrative_boundaries`**.

### Response `data`

`locationId`, `name`, `fullName` (VD "Phường Ba Đình, Hà Nội"), `level` (PROVINCE|WARD), `parentId`, `lat`, `lon` (tâm vùng), `source` (GPS|MANUAL|DEFAULT), `matchedBy` (CONTAINS|NEAREST).

### Quy tắc nghiệp vụ

- Ưu tiên vị trí mặc định nếu có; chỉ bỏ qua khi user chủ động đổi.
- Từ chối quyền GPS, lỗi định vị: BE không tham gia; FE chuyển sang chọn thủ công (UC2.2).
- Không lưu tọa độ thô của guest.

---

## 3. UC2.2 – Tra cứu dự báo theo địa điểm

**Mục tiêu BE:** tìm kiếm/gợi ý địa điểm hành chính và quản lý lịch sử tìm kiếm. Dữ liệu dự báo sau khi chọn lấy qua API UC2.3–2.5.

### API

| Method | Endpoint | Auth | Mô tả |
| --- | --- | --- | --- |
| GET | `/api/v1/locations/search?q=&limit=10&level=` | Public | Autocomplete |
| GET | `/api/v1/locations/recent` | User | Danh sách địa điểm xem gần đây (mới nhất trước) |
| POST | `/api/v1/locations/recent` | User | Body `{ "locationId": 123 }` – ghi nhận lượt chọn |
| DELETE | `/api/v1/locations/recent/{locationId}` | User | Xóa 1 mục lịch sử |

### Quy tắc `search`

- `q` tối thiểu 2 ký tự (sau trim), tối đa 100; `limit` mặc định 10, tối đa 20.
- Tìm **không phân biệt dấu và hoa/thường** ("ba dinh" khớp "Ba Đình"): lưu cột `search_name` đã bỏ dấu + index (`pg_trgm` hoặc tương đương); ưu tiên khớp tiền tố, rồi khớp chứa.
- Mỗi kết quả bắt buộc có `fullName` và `level` để phân biệt tên trùng: *"Ba Đình, Hà Nội"* vs *"Ba Đình, Thanh Hóa"*.
- Sắp xếp: độ khớp → cấp (tỉnh trước phường khi khớp bằng nhau) → tên.
- Không có kết quả: `200` + `data: []` (FE hiện "Không tìm thấy địa điểm phù hợp"); không trả 404.

### Quy tắc lịch sử

- `POST recent` là **upsert**: đã có cặp (user, location) thì chỉ cập nhật `searched_at`.
- Giữ tối đa **10** mục/user (cấu hình); vượt → xóa mục cũ nhất.
- Chọn địa điểm ở UC2.2 **không** đổi vị trí mặc định; đổi mặc định là hành động riêng ở M6.4.
- Guest: không lưu BE (FE dùng local storage).

---

## 4. UC2.3 – Dự báo theo giờ trong ngày

### API

`GET /api/v1/forecast/hourly?locationId=&date=&hours=`

| Tham số | Bắt buộc | Mặc định | Ghi chú |
| --- | --- | --- | --- |
| `locationId` | Có | – |  |
| `date` | Không | Hôm nay (GMT+7) | `yyyy-MM-dd` |
| `hours` | Không | 24 | Cần chốt 24/48/72; BE giới hạn theo `forecast.hourly.max-hours` |

### Response `data`

`locationId`, `timezone`, `generatedAt`, `modelVersionId`, `source`, và `items[]`, mỗi phần tử gồm:

`time`, `temperature`, `humidity`, `precipitationMm`, `precipitationProbability` (0–1), `cloudCover` (%), `windSpeed`, `windDirection`, `pressure`, `uvIndex` (nullable), `visibility`, `condition` {`code`, `description`, `icon`}, `isCurrent` (boolean).

`meta`: `requestedHours`, `returnedHours`, `warnings[]`.

### Quy tắc nghiệp vụ

- `isCurrent = true` cho đúng **1** mốc giờ gần nhất với thời điểm hiện tại (làm tròn xuống).
- Khi không truyền `date` hoặc `date` = hôm nay: trả từ giờ hiện tại đến hết `hours` giờ tới; `date` khác: trả 24 mốc của ngày đó (nếu nằm trong tầm dữ liệu).
- Chỉ số không áp dụng (UV ban đêm) → `null`.
- `date` ngoài tầm dữ liệu → `400 INVALID_PARAMETER` kèm khoảng hợp lệ.
- Không có dữ liệu giờ → `200`, `items: []`, `meta.warnings = ["NO_DATA"]`; FE gợi ý chuyển sang UC2.4.
- Cache theo `locationId` + khung giờ, TTL 10–15 phút (đồng bộ chu kỳ cập nhật nguồn).

---

## 5. UC2.4 – Dự báo 7 hoặc 10 ngày

### API

`GET /api/v1/forecast/daily?locationId=&days=7`

- `days` ∈ {7, 10}, mặc định 7; giá trị khác → `400`.

### Response `data`

`locationId`, `generatedAt`, `modelVersionId`, `source`, và `items[]`, mỗi phần tử gồm:

`date`, `condition` {`code`, `description`, `icon`}, `tempMax`, `tempMin`, `precipitationProbability`, `humidityAvg`, `windSpeedAvg`, `windDirectionDominant`, `confidence` (nullable, 0–1, chỉ có khi model cung cấp).

`meta`: `requestedDays`, `availableDays`, `warnings[]`.

### Quy tắc nghiệp vụ

- **Trạng thái đại diện trong ngày:** lấy trạng thái xuất hiện nhiều nhất trong các mốc giờ 06:00–18:00; nếu hòa, chọn trạng thái nghiêm trọng hơn (mưa > mây > nắng). Quy tắc nằm trong một class cấu hình được, có unit test.
- **Hướng gió đại diện:** trung bình vector (không trung bình số học của độ, tránh lỗi 350° và 10°).
- Nguồn/model chỉ có `N < days` ngày: trả `N` ngày, `meta.availableDays = N`, `meta.warnings = ["FORECAST_RANGE_LIMITED"]`; FE hiển thị giới hạn.
- Ngày càng xa sai số càng lớn: BE trả `confidence` nếu có; nếu không, FE hiển thị ghi chú chung "dự báo xa có sai số cao hơn".
- "Xem chi tiết ngày": FE gọi lại UC2.3 với `date`. Nếu ngày đó ngoài tầm dữ liệu theo giờ, FE chỉ mở rộng thông tin ngày từ response này; **không** cần endpoint riêng.
- Cache TTL 30–60 phút.

---

## 6. UC2.5 – Đối chiếu với ngày trước đó

### API

`GET /api/v1/forecast/compare-yesterday?locationId=`

### Nguồn dữ liệu

- **Hôm qua:** *dữ liệu quan trắc thực tế* từ `observed_weather_history` (không phải dự báo cũ của hôm qua).
- **Hôm nay:** tổng hợp ngày hôm nay (giá trị quan trắc đến thời điểm hiện tại, bổ sung dự báo cho phần còn lại). Cần chốt (Câu hỏi mở #4); mặc định đề xuất dùng tổng hợp dự báo cả ngày hôm nay và trả kèm `todayBasis`.

### Response `data`

`locationId`, `yesterdayDate`, `todayDate`, `todayBasis` (OBSERVED|FORECAST|MIXED), `available` (boolean), và `metrics[]`, mỗi phần tử gồm:

`metric` (TEMP_AVG, TEMP_MAX, TEMP_MIN, HUMIDITY_AVG, PRECIP_TOTAL, WIND_SPEED_AVG, PRESSURE_AVG), `unit`, `yesterday`, `today`, `delta` (= today − yesterday), `trend` (UP|DOWN|FLAT).

### Quy tắc nghiệp vụ

- `trend = FLAT` khi `|delta| < epsilon` theo từng chỉ số (bảng cấu hình, VD nhiệt độ 0.5°C, độ ẩm 2%).
- Ngày "hôm qua" = 00:00–23:59 giờ địa phương; tổng hợp (avg/max/min/sum) làm ở BE từ bản ghi quan trắc theo giờ.
- Chỉ số thiếu một vế → `delta` và `trend` = `null`, không loại cả bảng.
- Vị trí không có trạm/dữ liệu lịch sử: `200`, `available = false`, `metrics = []`, `meta.warnings = ["NO_COMPARISON_DATA"]`; FE ẩn khối và hiện "Chưa có dữ liệu đối chiếu cho khu vực này".
- Phường chưa có trạm riêng: ánh xạ về trạm/ô lưới gần nhất qua bảng mapping, trả `meta.stationDistanceKm` để minh bạch.
- **Phụ thuộc pipeline:** cần job định kỳ (đề xuất mỗi giờ) ghi quan trắc vào `observed_weather_history`. Không có job này, UC2.5 không triển khai được.

---

## 7. Mô hình dữ liệu liên quan

| Bảng | Cột chính | Ghi chú |
| --- | --- | --- |
| `administrative_boundaries` | id, parent_id (self-ref), level, code, name, search_name, geom, centroid_lat, centroid_lon | Tối đa cấp phường; index GIST trên `geom`, trigram trên `search_name` |
| `user_search_history` | id, user_id, location_id, searched_at | UNIQUE(user_id, location_id) |
| `user_preferences` | user_id, default_location_id, … | Thuộc M6.4; UC2.1 chỉ đọc |
| `hourly_forecasts` | location_id, forecast_time, các chỉ số, generated_at, model_version_id, source | UNIQUE(location_id, forecast_time, model_version_id); index (location_id, forecast_time) |
| `daily_forecasts` | location_id, forecast_date, tempMax/Min, precip_prob, humidity_avg, wind…, condition_code, confidence, model_version_id | UNIQUE(location_id, forecast_date, model_version_id) |
| `observed_weather_history` | location_id, observed_at, các chỉ số thực đo, station_id | Index (location_id, observed_at) |
| `ai_model_versions` | id, name, purpose, status, deployed_at | Tham chiếu từ các bảng dự báo |

---

## 8. Yêu cầu phi chức năng

- **Hiệu năng:** p95 \< 300 ms với dữ liệu đã cache; `resolve` \< 200 ms (index không gian bắt buộc).
- **Cache:** Redis, key theo `locationId`; timeout gọi nguồn ngoài 3–5 s, retry có backoff; khi nguồn lỗi và còn cache cũ → trả cache cũ kèm `meta.stale = true` và `generatedAt`.
- **Rate limit** cho endpoint public (theo IP), đặc biệt `search` và `resolve`.
- **Bảo mật:** endpoint `/recent` và `/current` yêu cầu JWT; phân quyền ở tầng BE (Spring Security), không dựa vào ẩn/hiện UI.
- **Log/Truy vết:** ghi `modelVersionId` và `source` cho mọi kết quả dự báo trả ra; không log tọa độ gắn với danh tính user ở mức INFO.

---

## 9. Tiêu chí chấp nhận (tóm tắt)

| UC | Tiêu chí |
| --- | --- |
| 2.1 | Tọa độ trong VN trả đúng phường/xã; ngoài VN trả `422`; điểm sát biển/biên trả phường gần nhất hoặc `404` theo ngưỡng |
| 2.2 | Tìm "ba dinh" ra "Ba Đình" kèm tỉnh; lịch sử không vượt 10 mục, không trùng; chọn địa điểm không đổi mặc định |
| 2.3 | Có đúng 1 mốc `isCurrent`; UV ban đêm là `null`; thiếu dữ liệu trả `200` + warning |
| 2.4 | `days` chỉ nhận 7/10; thiếu ngày trả `availableDays` đúng; hướng gió đại diện tính vector |
| 2.5 | Dữ liệu hôm qua lấy từ quan trắc; thiếu dữ liệu trả `available=false`; `delta`/`trend` tính đúng theo epsilon |

---

## 10. Câu hỏi mở cần chốt

1. **Guest và UC2.1:** bảng use case ghi "User, Researcher, Admin" còn đặc tả gốc ghi "Tất cả". Khách chưa đăng nhập có dùng được dự báo theo vị trí không? (Tài liệu này giả định có.)
2. **Độ dài dự báo giờ:** 24, 48 hay 72 giờ? Phụ thuộc gói OpenWeather/khả năng model AI.
3. **Tầm dự báo ngày:** nguồn hiện tại có đủ 10 ngày không? Nếu chỉ 7–8 ngày thì có bỏ lựa chọn 10 ngày không?
4. **Định nghĩa "hôm nay" ở UC2.5:** quan trắc đến hiện tại, dự báo cả ngày, hay kết hợp?
5. **Nguồn quan trắc lịch sử:** dùng API lịch sử của OpenWeather hay tự thu thập và lưu hằng giờ? Ảnh hưởng chi phí và độ trễ.
6. **Ranh giới hành chính:** dùng phiên bản địa giới nào (trước/sau sáp nhập tỉnh)? Ảnh hưởng dữ liệu seed `administrative_boundaries`.
7. **Ngưỡng `NEAREST`** (khoảng cách tối đa khi điểm không nằm trong polygon nào) và bảng epsilon cho `trend` cần đội khí tượng xác nhận.