# ai-engine — WeatherTwin AI (FastAPI, cổng 8090)

Server Python phục vụ model AI cho **mô phỏng what-if** (Module 3) và **dự báo**, cùng pipeline huấn luyện
**WeatherTwin-Net**: emulator thời tiết khu vực Việt Nam trên lưới ERA5, bước 6 giờ, cuộn tự hồi quy (bản đầu: U-Net;
sau này ConvLSTM / Swin U-Net cùng giao diện).

> **Không có model mẫu / baseline nào được đóng gói** (quyết định của người dùng). Khi chưa có model `DEPLOYED` trong
> `weather_db.ai_model_versions`, `/v1/simulate` và `/v1/forecast` trả **503 `model.unavailable`**.

## 1. Kiến trúc

```
                    (JWT, gateway)                         (nội bộ, không qua gateway)
FE ──► api-gateway ──► simulation-service (8085) ──HTTP──► ai-engine (8090, FastAPI)
                              │  GET /health, POST /v1/simulate,      │
                              │  POST /v1/models/reload               │ registry: đọc ai_model_versions
                              ▼                                       ▼   (status DEPLOYED) → nạp plugin
                        MongoDB weather_db ◄──────────────────────────┘   từ artifactPath/model.json
                        (ai_model_versions, observed_weather_history,
                         forecast_archive, administrative_boundaries)

Huấn luyện (Colab / Kaggle GPU):
 CDS ERA5 ─download_era5─► NetCDF tháng ─preprocess_era5─► kho lưới 6 h (memmap)
   ─train─► run (best.pt, stats, khí hậu) ─rollout─► kỹ năng 6..72 h ─export─► artifact ─register_model─► DRAFT
 Open-Meteo Archive ─backfill_openmeteo_archive─► parquet (+ observed_weather_history) ─► đánh giá tại 34 tỉnh
 weather_db ─export_mongo─► parquet (quan trắc, forecast_archive) ─► đánh giá / hiệu chỉnh sai số
```

Thư mục:

| Đường dẫn | Nội dung |
|---|---|
| `app/` | FastAPI: `main.py` (app, lifespan, nạp lại định kỳ, log request), `api/routes.py`, `inference.py` (kiểm tra giới hạn, chọn model), `registry.py` (nạp plugin từ Mongo), `models/base.py` (`WeatherModel`), `schemas.py`, `errors.py`, `config.py`, `logging_config.py` |
| `models_impl/` | `unet_emulator.py:UNetEmulator` (plugin cho artifact do `training/export.py` xuất), `emulator_core.py` (phần lõi dùng chung train/serving) |
| `training/` | pipeline huấn luyện (mục 5) |
| `tests/` | pytest (server + pipeline) |
| `artifacts/` | nơi đặt artifact model trên máy chạy engine (gitignore) |

## 2. Chạy server

```powershell
cd ai-engine
python -m venv .venv
.venv\Scripts\python -m pip install --no-cache-dir -r requirements-dev.txt   # server + pytest
# Chỉ khi triển khai model PyTorch (UNetEmulator) trên máy này - bản CPU:
.venv\Scripts\python -m pip install --no-cache-dir torch --index-url https://download.pytorch.org/whl/cpu
.venv\Scripts\python -m app            # http://127.0.0.1:8090 , kiểm tra: GET /health
```
Linux/macOS: `.venv/bin/python ...`. Tương đương: `uvicorn app.main:app --port 8090`. Swagger: `/docs`.

Biến môi trường (mẫu `.env.example`, đặt trong shell hoặc file `ai-engine/.env`):

| Biến | Mặc định | Ý nghĩa |
|---|---|---|
| `WEATHER_MONGODB_URI` | `mongodb://localhost:27017/weather_db` | Mongo chứa `ai_model_versions` (chỉ đọc) |
| `AI_ENGINE_HOST` / `AI_ENGINE_PORT` | `127.0.0.1` / `8090` | địa chỉ nghe (engine không xác thực người dùng → chỉ mở nội bộ) |
| `AI_ENGINE_RELOAD_INTERVAL_SECONDS` | `300` | tự nạp lại model định kỳ; `0` = tắt |
| `AI_ENGINE_LOAD_STATUSES` | `DEPLOYED` | thêm `TESTING` (`DEPLOYED,TESTING`) để thử model trước khi triển khai |
| `AI_ENGINE_ARTIFACTS_ROOT` | `ai-engine/artifacts` | gốc của `artifactPath` tương đối |
| `AI_ENGINE_DEVICE` | `cpu` | `cpu` / `cuda` / `auto` |
| `AI_ENGINE_MAX_HOURS` / `AI_ENGINE_MAX_REGIONS` | `168` / `500` | giới hạn request |
| `AI_ENGINE_API_KEY` | (trống) | khi đặt: mọi endpoint trừ `/health` cần header `X-Api-Key` |
| `AI_ENGINE_LOG_FORMAT` / `AI_ENGINE_LOG_LEVEL` | `json` / `INFO` | log một dòng JSON / sự kiện (hoặc `text`) |

Test: `.venv\Scripts\python -m pytest` (dùng Mongo local, mỗi test một DB ngẫu nhiên `wt_ai_engine_test_*` và xóa
ngay sau đó; test huấn luyện tự bỏ qua nếu chưa cài torch / pyyaml / pandas).

## 3. Hợp đồng API (simulation-service dùng)

Chỉ số (khớp `WeatherMetrics` của service2): `temp` °C, `humidity` %, `precipitation` mm/h, `windSpeed` **m/s**,
`pressure` hPa (mực biển), `cloudCover` %. Thời điểm ISO-8601; không kèm múi giờ = UTC; phản hồi luôn `...Z`.
Thiếu số liệu = `null` (không thay bằng 0).

- `GET /health` → `{"status":"UP","version":"0.1.0","loadedModels":[{"id","name","version","purpose"}], "failedModels":[{"id","name","version","purpose","error"}], "lastReloadAt", "mongoReachable"}` (3 trường cuối là bổ sung).
- `POST /v1/models/reload` → nạp lại mọi model `DEPLOYED`, trả như `/health`.
- `POST /v1/simulate`:
  ```json
  {"sessionId": "...", "modelVersionId": "...", "start": "2026-10-20T00:00:00Z", "hours": 24, "stepHours": 1,
   "regions": [{"regionCode": "01", "lat": 21.0, "lon": 105.8,
                "baseline": [{"time": "2026-10-20T00:00:00Z", "temp": 25.1, "humidity": 80, "precipitation": 0.2,
                              "windSpeed": 2.6, "pressure": 1010.2, "cloudCover": 60}]}],
   "adjustments": {"global": {"temperature": 2.0, "humidity": -10, "precipitation": 30, "windSpeed": 0, "pressure": 0, "cloudCover": 0},
                   "areas": [{"regionCodes": ["01", "26"], "params": {"temperature": 3.0}}]}}
  ```
  → `{"modelVersionId": "...", "results": [{"regionCode": "01", "hours": [{"time", "temp", "humidity", "precipitation", "windSpeed", "pressure", "cloudCover"}]}]}`
  với các mốc `start, start + stepHours, ...` (< `start + hours`).
  `temperature`, `humidity`, `pressure`, `cloudCover` là **cộng thêm**; `precipitation`, `windSpeed` là **phần trăm**
  (≥ −100). Tham số có giá trị trong một `area` **thay thế** tham số `global` cùng tên cho các vùng của area đó
  (area sau thắng area trước); mã vùng trong `areas` phải có trong `regions`. `modelVersionId` bỏ trống = model
  `DEPLOYED` purpose `SIMULATION` mới nhất (theo `deployedAt`).
- `POST /v1/forecast`: `{"modelVersionId"?, "start", "hours", "stepHours"?: 1, "regions": [{"regionCode", "lat", "lon", "history": [<mốc giờ như trên, ~48 h quan trắc gần nhất>]}]}` → cùng dạng phản hồi.
- Lỗi (thân `{"code", "message"}`): **503 `model.unavailable`** (không có model nạp cho purpose / id, hoặc model không
  hỗ trợ thao tác), **422 `request.invalid`** (sai kiểu / thiếu trường; kèm `detail` chuẩn FastAPI), **400
  `request.invalid`** (vượt giới hạn, `regionCode` lặp, vùng ngoài lưới model...), **500 `model.failed`** (model chạy
  lỗi), **401 `auth.unauthorized`** (chỉ khi đặt `AI_ENGINE_API_KEY`).

## 4. Plugin model và registry

Bản ghi `ai_model_versions` (`status` thuộc `AI_ENGINE_LOAD_STATUSES`) → `artifactPath` (tuyệt đối hoặc tương đối
`AI_ENGINE_ARTIFACTS_ROOT`) là thư mục có `model.json`:

```json
{"entrypoint": "models_impl.unet_emulator:UNetEmulator", "purpose": ["SIMULATION", "FORECAST"],
 "inputs": [...], "outputs": [...], "normalization": "stats.json", "weights": "model.pt", ...}
```
- `entrypoint` = lớp con `app.models.base.WeatherModel` (`load(artifact_dir, meta)`, `simulate(req)`, `forecast(req)`,
  `purpose`); tìm file module trong thư mục artifact trước (nạp dưới tên riêng theo id model), không có thì import từ
  `ai-engine/` (vd. `models_impl`). Mã trong artifact được thực thi → chỉ ADMIN đăng ký artifact tin cậy.
- `purpose` của manifest (chuỗi, `"A|B"` hoặc danh sách) phải chứa `purpose` của bản ghi, nếu không model bị báo lỗi.
- Nạp lại giữ nguyên instance khi artifact không đổi (cùng thư mục, mtime `model.json` và file trọng số); model không
  còn `DEPLOYED` bị gỡ. Model nạp lỗi không chặn model khác, lỗi hiện ở `failedModels` của `/health`.
- Mỗi model chạy tuần tự từng request (khóa riêng); endpoint suy luận chạy trong threadpool.

### UNetEmulator: từ request cấp tỉnh tới lưới và ngược lại

Artifact: `model.json`, `model.pt` (state_dict, kiến trúc `training.models.unet:UNet`; hoặc TorchScript với
`--format torchscript`), `stats.json` (chuẩn hóa – chỉ tính trên tập train), `static.npz` (lưới lat/lon + land-sea mask,
địa hình), `climatology.npz` (trung bình theo tháng × 00/06/12/18 UTC).

1. **Điều kiện ban đầu**: nền = khí hậu (tháng, khung giờ) của mốc `start`; dị thường tại tâm các tỉnh = giá trị
   baseline (mô phỏng) / quan trắc (dự báo) − nền nội suy song tuyến tại lat/lon; trải ra lưới bằng **nội suy tối ưu
   (OI) hiệp phương sai Gauss** (`analysis.lengthScaleKm` 250 km), tắt dần về khí hậu ở xa. Độ ẩm → điểm sương,
   tốc độ gió → u/v giữ hướng của nền, mưa = trung bình 6 giờ. Biến tầng cao (nếu có) giữ khí hậu.
2. **Mô phỏng**: điều chỉnh hiệu lực của từng tỉnh được trải ra lưới — đủ giá trị trong `perturbationRadiusKm`
   (50 km) quanh tâm tỉnh, tắt dần Gauss `perturbationLengthScaleKm` (150 km) ra ngoài, tỉnh kề nhau không bị trộn
   (`perturbationBlendKm` 30 km) — rồi áp như **nhiễu điều kiện ban đầu** (tăng nhiệt giữ nguyên độ ẩm tương đối trừ
   khi chỉnh cả `humidity`; gió nhân u/v; mưa nhân; mây giới hạn 0–100). Cuộn song song bản đối chứng và bản nhiễu
   `⌈hours/6⌉` bước. Kết quả tại tỉnh = **baseline + (nhiễu − đối chứng)** (mưa, tốc độ gió: baseline × tỉ số
   nhiễu/đối chứng), lấy mẫu song tuyến tại lat/lon, nội suy tuyến tính từ bước 6 h về `stepHours`. Không có điều chỉnh
   nào → trả đúng baseline; giờ thiếu baseline → `null`.
3. **Dự báo**: phân tích tại mốc quan trắc cuối cùng ≤ `start` (và 6 giờ trước đó), cuộn tới `start + hours`, trả giá
   trị tuyệt đối tại tâm tỉnh (từ chối nếu quan trắc cũ hơn `forecast.maxInitAgeHours`, mặc định 240 h).

## 5. Huấn luyện (Colab / Kaggle, GPU)

Kho dữ liệu chuẩn (`training/datasets/gridded.py`): `data.npy` (T, C, H, W) float32 memmap, `times.npy`, `static.npy`,
`meta.json`. Biến state: `t2m`, `d2m` °C, `u10`, `v10` m/s, `msl` hPa, `tp` mm/h (trung bình 6 h trước mốc, biến đổi
log1p khi chuẩn hóa), `tcc` %, + tùy chọn `z/t/u/v/q` ở 850/500 hPa. Mạng nhận `[state(t) | state(t−6h) | static |
sin/cos ngày-trong-năm, giờ]` đã chuẩn hóa, dự đoán phần dư 6 h đã chuẩn hóa (lớp cuối khởi tạo 0 = persistence).

**Bước 0 – Colab** (Runtime → GPU T4) hoặc Kaggle (Accelerator GPU P100/T4, bật Internet):
```bash
from google.colab import drive; drive.mount('/content/drive')       # lưu dữ liệu/artifact lâu dài trên Drive
!git clone <repo> && cd Weather_Forecast_Backend/ai-engine
!pip install -q -r training/requirements-train.txt                   # torch có sẵn, không cài đè
%cd /content/Weather_Forecast_Backend/ai-engine
!python -m training.train --config configs/smoke.yaml                # kiểm tra nhanh trên dữ liệu tổng hợp (CPU/GPU)
```
**Bước 1 – tài khoản CDS**: đăng ký https://cds.climate.copernicus.eu, chấp nhận giấy phép "ERA5 hourly data on single
levels" (+ "pressure levels" nếu dùng), tạo `~/.cdsapirc`:
```bash
!printf "url: https://cds.climate.copernicus.eu/api\nkey: <TOKEN>\n" > ~/.cdsapirc
```
**Bước 2 – tải ERA5** (theo tháng, chạy lại được; đặt `--out-dir` trên Drive):
```bash
!python -m training.data.download_era5 --years 2010-2024 --out-dir /content/drive/MyDrive/wt/era5_raw --static
#   thêm tầng cao: --pressure-levels 850,500 ; lưới thô hơn (nhẹ 4 lần): --grid 0.5 ; xem request: --dry-run
```
Ước lượng: lưới 0.25° (81×81), 7 biến theo giờ ≈ 50–140 MB/tháng (≈ 10–25 GB cho 15 năm); hàng đợi CDS có thể mất vài
phút tới vài giờ mỗi request — nên bắt đầu với 2015–2024.

**Bước 3 – tiền xử lý** thành kho 6 giờ (≈ 0.18 GB/năm cho 7 biến bề mặt):
```bash
!python -m training.data.preprocess_era5 --raw-dir /content/drive/MyDrive/wt/era5_raw --out-dir data/era5_vn_6h
```
**Bước 4 – huấn luyện**: sửa `data.store`, `data.split` (chia theo thời gian; thống kê + khí hậu chỉ tính trên train)
trong `training/configs/era5_vn.yaml` rồi:
```bash
!python -m training.train --config configs/era5_vn.yaml --out-dir /content/drive/MyDrive/wt/runs/unet-v1
#   ngắt giữa chừng: thêm --resume ; GPU 4 GB (RTX 3050): batch_size 4-8, base_channels 24
```
Có AMP (fp16/bf16), clip gradient, cosine LR + warmup, early stopping (`patience`), checkpoint `last.pt`/`best.pt`,
`metrics.json` (RMSE/MAE 6 h theo 6 chỉ số so với persistence), `rollout_steps` > 1 để huấn luyện cuộn nhiều bước.

**Bước 5 – đánh giá cuộn** 6–72 h so với persistence và khí hậu (thêm `--obs-parquet data/openmeteo_archive` để
chấm tại tâm 34 tỉnh):
```bash
!python -m training.rollout --run /content/drive/MyDrive/wt/runs/unet-v1 --steps 12
```
**Bước 6 – export** (tự kiểm tra bằng `UNetEmulator`), rồi cập nhật chỉ số 24/48/72 h vào manifest:
```bash
!python -m training.export --run /content/drive/MyDrive/wt/runs/unet-v1 --out /content/drive/MyDrive/wt/artifacts/weathertwin-unet-1.0.0
!python -m training.rollout --artifact /content/drive/MyDrive/wt/artifacts/weathertwin-unet-1.0.0 --store data/era5_vn_6h --range 2023-01-01 2024-12-31T18:00:00 --update-artifact
```
**Bước 7 – đưa lên server**: tải thư mục artifact về và chép vào `ai-engine/artifacts/weathertwin-unet-1.0.0` trên máy
chạy engine; cài torch (CPU là đủ cho lưới 81×81). **Bước 8 – đăng ký** (DRAFT, không tự triển khai):
```powershell
.venv\Scripts\python -m training.register_model --artifact artifacts/weathertwin-unet-1.0.0 --version 1.0.0 --purpose SIMULATION --name WeatherTwin-Net --changelog "U-Net ERA5 2010-2021"
```
(`--mongo-uri` hoặc biến `WEATHER_MONGODB_URI` nếu Mongo không ở localhost; đăng ký thêm một bản `--purpose FORECAST` nếu
muốn dùng cho dự báo).
**Bước 9 – triển khai**: trang "Dữ liệu & AI" → "Model AI" (ADMIN) chuyển `TESTING` rồi `DEPLOYED`; simulation-service
gọi `POST /v1/models/reload`, `GET /health` thấy id model trong `loadedModels`, trang Mô phỏng hết báo "chưa có model".

### Dữ liệu cấp tỉnh (đánh giá / hiệu chỉnh sai số)

- `python -m training.data.backfill_openmeteo_archive --start-year 2015 --end-year 2025 [--regions 01,79] [--to-mongo]`:
  Open-Meteo Archive cho 34 tâm tỉnh (Mongo `administrative_boundaries` hoặc `database/mongodb/data/provinces-34.geojson`),
  đúng 20 biến / tên trường / đơn vị như service2 (gió m/s, `pressure` = mực biển, `metricsVersion` 2, kèm `cloudBase`,
  `thunderRisk`), ra `data/openmeteo_archive/<tỉnh>/<năm>.parquet`. Giới hạn lượt có trọng số theo giờ/ngày, thử lại khi
  429/5xx. `--to-mongo` ghi `observed_weather_history` (`meta.sourceCode = OPEN_METEO_ARCHIVE`), xóa đúng khoảng trước
  khi ghi, **không bao giờ ghi 3 ngày gần nhất** (service2 quản lý).
- `python -m training.data.export_mongo --what observations forecast-archive --from 2025-01-01 --out data/export`:
  `observed_weather_history` và `forecast_archive` (dạng dài: `issuedAt`, `validTime`, `leadHours`) ra parquet.
- `training/datasets/stations.py`: gộp parquet, khối giờ đều (T, tỉnh, chỉ số), `ProvinceWindowDataset` (48 h lịch sử
  → 72 h tương lai) cho hiệu chỉnh sai số cấp tỉnh.

## 6. Lộ trình mô hình

U-Net (bản này) → ConvLSTM / Swin U-Net: thêm lớp trong `training/models/`, giữ giao diện đầu vào/ra của
`EmulatorStepper` (`models_impl/emulator_core.py`) và ghi `architecture.entrypoint` tương ứng vào manifest khi export —
`UNetEmulator` và server không phải sửa.
