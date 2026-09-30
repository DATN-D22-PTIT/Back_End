# service1 – dựng dữ liệu địa lý tĩnh (`src/main/resources/geo/**`)

Script trong thư mục này tạo lại toàn bộ tài nguyên địa lý mà service1 nạp khi khởi động
(ranh giới 34 tỉnh / 3.321 xã theo sắp xếp đơn vị hành chính 2025, dữ liệu point-in-polygon
cho MongoDB, vùng phủ Hoàng Sa / Trường Sa, chỉ mục tìm kiếm, địa danh).

## Phiên bản dữ liệu

| Mục | Giá trị |
|---|---|
| Ranh giới & danh mục | thanglequoc/vietnamese-provinces-database **v5.2.0**, LatestDecree `388/NQ-UBTVQH16`, GeneratedAt 2026-09-20 |
| Thuộc tính 34 tỉnh | NamLee1810 `vn-34-provinces.geojson` (bản trong `weather_forecast_frontend/public/geo/`) |
| Tâm xã | open-admin-data (3.321 điểm xã/phường) |
| Toạ độ địa danh | OpenStreetMap Nominatim (tra một lần, lưu trong `cache/nominatim.json`) + toạ độ tham chiếu |

## Kết quả

| File | Nội dung | Số lượng | Kích thước (gz / giải nén) |
|---|---|---|---|
| `geo/provinces.geojson.gz` | 34 tỉnh để hiển thị: mapshaper `-simplify 5% weighted keep-shapes`, precision 1e-4 | 34 | 32 KB / 0,11 MB |
| `geo/communes/{pc}.geojson.gz` | xã/phường/đặc khu theo tỉnh, 10% weighted keep-shapes, precision 1e-5, **không `-clean`** | 34 file, 3.321 | 3,8 MB / 15,9 MB |
| `geo/pip/provinces-pip.geojson.gz` | tỉnh cho `$geoIntersects` (8%, đã sửa hình học) | 34 | 52 KB / 0,2 MB |
| `geo/pip/communes-pip.geojson.gz` | xã cho `$geoIntersects` (15%, đã sửa hình học) | 3.321 | 5,7 MB / 23 MB |
| `geo/special-zones.geojson` | 2 đa giác phủ `HOANG_SA`, `TRUONG_SA` (24 và 25 đỉnh) | 2 | 3,5 KB |
| `geo/units-index.json.gz` | chỉ mục tìm kiếm 34 tỉnh + 3.321 xã | 3.355 | 145 KB / 0,84 MB |
| `geo/landmarks.json` | địa danh / điểm du lịch, đủ 34 tỉnh | 150 | 53 KB |

Thuộc tính:

- **provinces**: `code, name` (tên NamLee1810, vd `Khánh Hòa`, `TP. Hồ Chí Minh`), `fullName`, `unitType` (`Tỉnh`/`Thành phố`),
  `areaKm2`, `population`, `headquarters` (null nếu "Đang cập nhật"), `mergedFrom` (rỗng nếu "không sáp nhập"),
  `region` (Miền Bắc / Miền Trung / Tây Nguyên / Miền Nam), `centroid [lon,lat]` (NamLee, nằm trên đất liền), `bbox`.
- **communes**: `code` (5 chữ số), `name`, `fullName` (đã chuẩn hoá `xã` → `Xã`), `unitType` (`Phường`/`Xã`/`Đặc khu`),
  `provinceCode`, `areaKm2`, `centroid [lon,lat]` (open-admin-data nếu điểm nằm trong xã: 2.755; nếu không thì
  point-on-surface shapely: 564; hai đặc khu dùng đảo chính: Hoàng Sa → đảo Hoàng Sa, Trường Sa → đảo Trường Sa Lớn).
- **pip**: `code, name, level` (+ `fullName, provinceCode` với xã); geometry luôn là `MultiPolygon`.
- **special-zones**: `zone, communeCode, provinceCode, communeLabel, mapLabel, labelPoint`.
- **units-index**: `code, name, fullName, level (PROVINCE|COMMUNE), unitType, provinceCode, provinceName, searchName, lat, lon, bbox`.
  `searchName` = chữ thường, bỏ dấu NFD, `đ→d` (giống `toSearchName()` trong `database/mongodb/03_seed_weather_db.js`).
- **landmarks**: `id, name, category, lat, lon, provinceCode, provinceName, communeCode, description, coordSource (nominatim|known)`.

## Chạy lại

Yêu cầu: Python 3.10 + `shapely>=2`, `pymongo` (chỉ cho bước kiểm chứng), Node.js (`npx -y mapshaper@0.6`),
MongoDB 8 tại `mongodb://localhost:27017` cho bước kiểm chứng.

```bash
export WF_RESEARCH_DIR=/path/to/research         # chứa tlq/, oad_wards.json, islands.json
export WF_NAMLEE_GEOJSON=/path/to/vn-34-provinces.geojson   # mặc định: ../../weather_forecast_frontend/public/geo/
python build_geo.py            # tỉnh, xã, pip, special-zones, units-index (~1-2 phút)
python verify_mongo_pip.py     # chèn TỪNG feature vào wf_test_s1_geo_<random> + 2dsphere, $geoIntersects, drop DB
python build_landmarks.py      # thêm --offline để chỉ dùng cache/nominatim.json
```

Nguồn `tlq/` = giải nén `json.zip` của bản phát hành thanglequoc (thư mục `json/geojson/{pc}_{slug}/…`
gồm 34 file tỉnh và 3.321 file xã) cùng `all_wards.geojson` (gộp các file xã, thêm `provinceCode`).
Nếu thiếu `tlq/out/prov/*.json`, `build_geo.py` tự tạo lại từ `all_wards.geojson` (10% weighted keep-shapes).

Các lệnh mapshaper được dùng (xem `run_mapshaper()` trong `build_geo.py`):

```
mapshaper -i prov_in.geojson  -simplify 5%  weighted keep-shapes -o precision=0.0001  prov_display.geojson
mapshaper -i prov_in.geojson  -simplify 8%  weighted keep-shapes -o precision=0.00001 prov_pip_raw.geojson
mapshaper -i all_wards.geojson -filter-fields code,provinceCode -simplify 15% weighted keep-shapes -o precision=0.00001 communes_pip_raw.geojson
mapshaper -i all_wards.geojson -filter-fields code,name,fullName,provinceCode,areaKm2 -simplify 10% weighted keep-shapes -o precision=0.00001 wards_10.geojson   # chỉ khi thiếu tlq/out/prov
```

**Không bao giờ dùng `-clean`**: nó làm mất xã 04402 (Phong Dụ Hạ) và 04423 (Phong Dụ Thượng); `mapshaper()` trong
`common.py` chặn cờ này và build luôn assert đủ 3.321 xã.

`work/` chứa file trung gian (đã `.gitignore`).

## Kiểm tra được assert khi build

- 34 tỉnh; 3.321 xã, mã 5 chữ số duy nhất, 04402 và 04423 có mặt; 20333 `Đặc khu Hoàng Sa` thuộc 48, 22736 `Đặc khu Trường Sa` thuộc 56.
- Phần hải đảo được giữ khi đơn giản hoá: bbox Đà Nẵng maxLon = 112,71 (> 112,5); Khánh Hòa maxLon = 117,83 (> 117), minLat = 7,18 (< 7,5).
- Tâm tỉnh (NamLee) nằm trong ranh giới tỉnh.
- Hình học PIP: `make_valid` → `set_precision(1e-5)` → bỏ phần không phải polygon / diện tích 0 → vòng ngoài CCW, lỗ CW → bỏ đỉnh trùng liên tiếp, vòng khép kín, bỏ vòng < 4 điểm. 4 xã không hợp lệ (tự cắt sau đơn giản hoá) đã được sửa.
- `verify_mongo_pip.py`: MongoDB 8.0.8 nhận **34/34 tỉnh, 3.321/3.321 xã, 2/2 vùng phủ** với index 2dsphere (0 feature bị từ chối).
  `$geoIntersects`: [105.8522,21.0287] → 01 / 00070 Phường Hoàn Kiếm; [106.6981,10.7725] → 79 / 26743 Phường Bến Thành;
  [108.2208,16.0678] → 48 / 20242 Phường Hải Châu; [112.3,16.5] (biển Hoàng Sa) → chỉ vùng phủ HOANG_SA (→ 48/20333);
  [114.35,10.38] → chỉ vùng phủ TRUONG_SA (→ 56/22736); Song Tử Tây → 56 + 22736; Trường Sa Lớn → 22736 + vùng phủ;
  Puerto Princesa, Kota Kinabalu, Brunei, Hải Khẩu, Tam Á → không trúng gì. DB tạm đã drop.
- Vùng phủ: bao lồi của xã đặc khu buffer 0,3°, đơn giản hoá 0,01° (< 200 đỉnh); TRUONG_SA được cắt bởi hộp
  109–118,3°E / 6,8–12°N và trừ đi đa giác loại trừ bờ biển Palawan/Balabac/Borneo. Không chứa Puerto Princesa
  [118.73,9.74], Kota Kinabalu [116.07,5.98], Brunei [114.94,4.94], [117.3,8.1], Brooke's Point, Quezon (Palawan),
  đất liền Nha Trang [109.2,12.2]; không đè lên bất kỳ xã nào khác (đất liền, Côn Đảo, Phú Quý, Lý Sơn…).
- Quét chủ quyền: không chuỗi nào trong `geo/**` chứa chữ Hán, `Sansha/Xisha/Nansha/Hainan/China/Taiwan/Trung Quốc/Đài Loan`,
  `Paracel/Spratly/Woody/Pattle`.

## Lưu ý dữ liệu

- Tên tỉnh hiển thị lấy theo DB (NamLee1810 `ten_tinh`, trùng với `03_seed_weather_db.js`), `fullName` tỉnh được thay tên tương ứng
  (vd nguồn `Tỉnh Khánh Hoà` → `Tỉnh Khánh Hòa`). Tên xã giữ nguyên nguồn thanglequoc.
- Các đảo nhỏ ở Hoàng Sa / Trường Sa có thể không phủ điểm trên biển hay cả đảo (vd Phú Lâm) sau đơn giản hoá → service phải
  fallback sang `special-zones.geojson` khi `$geoIntersects` trên tỉnh/xã không trúng.
- mapshaper báo 92 giao cắt giữa các xã không tự sửa được ở mức 15%; sau khi sửa từng hình vẫn còn 22 cặp xã chồng lấn nhỏ
  (> 1e-8 độ²) → một điểm sát ranh giới có thể trúng 2 xã, service nên lấy kết quả đầu tiên.
- Địa danh: Nominatim được hỏi 1 request/giây với User-Agent `WeatherTwinAI/1.0 (student capstone; https://github.com/DATN-D22-PTIT/Back_End)`,
  `countrycodes=vn`. Chỉ nhận kết quả khi PIP (ranh giới xã gốc, đầy đủ độ phân giải) rơi đúng tỉnh mới kỳ vọng **và** cách toạ độ
  tham chiếu ≤ 8 km (loại các chỗ trùng tên); nếu không thì dùng toạ độ tham chiếu (cũng phải qua PIP). 118 toạ độ từ Nominatim, 32 toạ độ
  tham chiếu. Đảo thuộc Hoàng Sa/Trường Sa **không** hỏi Nominatim (trả tên hành chính nước ngoài); toạ độ lấy từ
  bản trích Overpass `islands.json`, chỉ dùng tên tiếng Việt. `provinceCode`/`communeCode` luôn được tính bằng PIP (4 điểm ven biển
  gán xã gần nhất trong 1 km; 5 đảo xa gán qua vùng phủ). Đỉnh Fansipan nằm cách ranh giới ~180 m về phía Lai Châu theo dữ liệu
  ranh giới nên được thay bằng `Khu du lịch Fansipan Legend` (Sa Pa, Lào Cai).

## Giấy phép và ghi công

- **thanglequoc/vietnamese-provinces-database** (MIT) – ranh giới và danh mục đơn vị hành chính (nguồn gốc: dữ liệu GIS
  của cơ quan nhà nước). Ghi công: "Dữ liệu đơn vị hành chính: thanglequoc/vietnamese-provinces-database v5.2.0".
- **NamLee1810** `vn-34-provinces.geojson` – tên, loại, dân số, trụ sở, sáp nhập, tâm tỉnh. Kho không ghi giấy phép → luôn ghi công:
  "Thuộc tính 34 tỉnh: NamLee1810".
- **open-admin-data** (CC BY 4.0) – toạ độ tâm xã. Ghi công: "Toạ độ xã: open-admin-data (CC BY 4.0)".
- **OpenStreetMap** (ODbL 1.0) – toạ độ địa danh qua Nominatim và toạ độ đảo qua Overpass. Ghi công: "© OpenStreetMap contributors".
- **mapshaper** (MPL-2.0) – công cụ đơn giản hoá, không phân phối kèm.
