# ai-engine — WeatherTwin AI (FastAPI, cổng 8090)

Server Python phục vụ model AI cho **mô phỏng what-if** (Module 3) — hệ thống **không dùng AI để dự báo** (trang chủ /
Dự báo dùng dữ liệu Open-Meteo): **WeatherTwin-Net**, emulator thời tiết khu vực Việt Nam trên lưới ERA5, bước 6 giờ,
cuộn tự hồi quy (bản đầu: U-Net; sau này Swin U-Net cùng giao diện).
Bài toán, thuật toán và pipeline **huấn luyện** nằm ở folder riêng [`ai-training/`](../ai-training/README.md).

> **Không có model mẫu / baseline nào được đóng gói** (quyết định của người dùng). Khi chưa có model `DEPLOYED` trong
> `weather_db.ai_model_versions`, `/v1/simulate` trả **503 `model.unavailable`**.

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

Huấn luyện (folder ai-training/, Colab / Kaggle GPU):
 CDS ERA5 ─download_era5─► NetCDF tháng ─preprocess_era5─► kho lưới 6 h (memmap)
   ─train─► run (best.pt, stats, khí hậu) ─rollout─► kỹ năng 6..72 h ─export─► artifact ─register_model─► DRAFT
 Open-Meteo Archive ─backfill_openmeteo_archive─► parquet (+ observed_weather_history) ─► đánh giá tại 34 tỉnh
 weather_db ─export_mongo─► parquet (quan trắc, forecast_archive) ─► đánh giá
```

Thư mục:

| Đường dẫn | Nội dung |
|---|---|
| `app/` | FastAPI: `main.py` (app, lifespan, nạp lại định kỳ, log request), `api/routes.py`, `inference.py` (kiểm tra giới hạn, chọn model), `registry.py` (nạp plugin từ Mongo), `models/base.py` (`WeatherModel`), `schemas.py`, `errors.py`, `config.py`, `logging_config.py` |
| `models_impl/` | `unet_emulator.py:UNetEmulator` (plugin cho artifact do `ai-training` xuất), `emulator_core.py` và `networks/` (kiến trúc mạng: `unet.py`) — phần lõi dùng chung với `ai-training` |
| `tests/` | pytest (server); test pipeline huấn luyện ở `ai-training/tests` |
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
ngay sau đó).

## 3. Hợp đồng API (simulation-service dùng)

Chỉ số (khớp `WeatherMetrics` của service2): `temp` °C, `humidity` %, `precipitation` mm/h, `windSpeed` **m/s**,
`pressure` hPa (mực biển), `cloudCover` %. Thời điểm ISO-8601; không kèm múi giờ = UTC; phản hồi luôn `...Z`.
Thiếu số liệu = `null` (không thay bằng 0).

- `GET /health` → `{"status":"UP","version":"0.1.0","loadedModels":[{"id","name","version","purpose"}], "failedModels":[{"id","name","version","purpose","error"}], "lastReloadAt", "mongoReachable"}` (3 trường cuối là bổ sung).
- `POST /v1/models/reload` → nạp lại mọi model `DEPLOYED`, trả như `/health`.
- `POST /v1/simulate`:
  ```json
  {"sessionId": "...", "modelVersionId": "...", "start": "2026-10-20T00:00:00Z", "hours": 24, "stepHours": 1,
   "regions": [{"regionCode": "01", "lat": 21.0, "lon": 105.8, "areaKm2": 3359.8,
                "baseline": [{"time": "2026-10-20T00:00:00Z", "temp": 25.1, "humidity": 80, "precipitation": 0.2,
                              "windSpeed": 2.6, "pressure": 1010.2, "cloudCover": 60}]}],
   "adjustments": {"global": {"temperature": 2.0, "humidity": -10, "precipitation": 30, "windSpeed": 0, "pressure": 0, "cloudCover": 0},
                   "areas": [{"regionCodes": ["01", "26"], "params": {"temperature": 3.0}}]},
   "mode": "SHOCK"}
  ```
  → `{"modelVersionId": "...", "results": [{"regionCode": "01", "hours": [{"time", "temp", "humidity", "precipitation", "windSpeed", "pressure", "cloudCover"}]}]}`
  với các mốc `start, start + stepHours, ...` (< `start + hours`).
  `temperature`, `humidity`, `pressure`, `cloudCover` là **cộng thêm**; `precipitation`, `windSpeed` là **phần trăm**
  (≥ −100). Tham số có giá trị trong một `area` **thay thế** tham số `global` cùng tên cho các vùng của area đó
  (area sau thắng area trước); mã vùng trong `areas` phải có trong `regions`. `modelVersionId` bỏ trống = model
  `DEPLOYED` purpose `SIMULATION` mới nhất (theo `deployedAt`).
  `mode` (mặc định `SHOCK`): `SHOCK` = áp điều chỉnh một lần vào trạng thái ban đầu rồi để model tự tiến triển;
  `SUSTAINED` = sau mỗi bước cuộn 6 giờ, **chỉ số được điều chỉnh** của bản kịch bản được kéo về (bản đối chứng + điều chỉnh) theo
  trọng số phủ (1 trong lõi vùng điều chỉnh, tắt dần ra ngoài như trường điều chỉnh) → điều chỉnh được duy trì trong vùng
  kịch bản; các chỉ số khác (10/12) và ngoài vùng do model tự tính (`EmulatorStepper.rollout(after_step=...)`). Chỉ vùng có tham số điều chỉnh khác 0 được trải ra lưới (cả trường điều chỉnh lẫn trọng số phủ);
  vùng gửi kèm với tham số 0 chỉ để dựng điều kiện ban đầu và đọc kết quả.
- **Đợt thời tiết có thật** (10/12): `GET /v1/events` → `[{"id", "type": "COLD_SURGE", "start", "hours", "source"}]` (mới nhất trước),
  đọc từ `artifacts/events/<id>/` (`event.json` + `state.npz`, tạo bằng `ai-training`: `training.build_events`, không commit).
  `POST /v1/simulate` có thêm `"event": {"id": "...", "strength": 0..2}` (`start` phải đúng giờ bắt đầu đợt, `hours` ≤ số giờ của đợt,
  sai → 400; khi đó bỏ qua `adjustments` / `mode`): điều kiện ban đầu là **bản đồ ERA5 đầy đủ** lúc `start − 6 h` và `start` thay cho
  khí hậu + nội suy 34 tỉnh; bản kịch bản nhân độ lệch so với khí hậu của mọi biến ở phía bắc (trọng số 0 tại 24°N, đủ từ 26°N) với
  `strength` (1 = như thật, 0 = không có khối khí, 1,5 = mạnh hơn 50%). `results` = baseline + (kịch bản − đối chứng); `replay` (cùng
  dạng `results`) = bản đối chứng, tức model tự tái hiện đợt, không dùng baseline.
- Lỗi (thân `{"code", "message"}`): **503 `model.unavailable`** (không có model nạp cho purpose / id, hoặc model không
  hỗ trợ thao tác), **422 `request.invalid`** (sai kiểu / thiếu trường; kèm `detail` chuẩn FastAPI), **400
  `request.invalid`** (vượt giới hạn, `regionCode` lặp, vùng ngoài lưới model...), **500 `model.failed`** (model chạy
  lỗi), **401 `auth.unauthorized`** (chỉ khi đặt `AI_ENGINE_API_KEY`).

## 4. Plugin model và registry

Bản ghi `ai_model_versions` (`status` thuộc `AI_ENGINE_LOAD_STATUSES`) → `artifactPath` (tuyệt đối hoặc tương đối
`AI_ENGINE_ARTIFACTS_ROOT`) là thư mục có `model.json`:

```json
{"entrypoint": "models_impl.unet_emulator:UNetEmulator", "purpose": ["SIMULATION"],
 "inputs": [...], "outputs": [...], "normalization": "stats.json", "weights": "model.pt", ...}
```
- `entrypoint` = lớp con `app.models.base.WeatherModel` (`load(artifact_dir, meta)`, `simulate(req)`, `purpose`); tìm file module trong thư mục artifact trước (nạp dưới tên riêng theo id model), không có thì import từ
  `ai-engine/` (vd. `models_impl`). Mã trong artifact được thực thi → chỉ ADMIN đăng ký artifact tin cậy.
- `purpose` của manifest (chuỗi, `"A|B"` hoặc danh sách) phải chứa `purpose` của bản ghi, nếu không model bị báo lỗi.
- Nạp lại giữ nguyên instance khi artifact không đổi (cùng thư mục, mtime `model.json` và file trọng số); model không
  còn `DEPLOYED` bị gỡ. Model nạp lỗi không chặn model khác, lỗi hiện ở `failedModels` của `/health`.
- Mỗi model chạy tuần tự từng request (khóa riêng); endpoint suy luận chạy trong threadpool.

### UNetEmulator: từ request cấp tỉnh tới lưới và ngược lại

Artifact: `model.json`, `model.pt` (state_dict, kiến trúc `models_impl.networks.unet:UNet`; hoặc TorchScript với
`--format torchscript`), `stats.json` (chuẩn hóa – chỉ tính trên tập train), `static.npz` (lưới lat/lon + land-sea mask,
địa hình), `climatology.npz` (trung bình theo tháng × 00/06/12/18 UTC).

1. **Điều kiện ban đầu**: nền = khí hậu (tháng, khung giờ) của mốc `start`; dị thường tại tâm các tỉnh = giá trị
   baseline − nền nội suy song tuyến tại lat/lon; trải ra lưới bằng **nội suy tối ưu
   (OI) hiệp phương sai Gauss** (`analysis.lengthScaleKm`, `analysis.noise`; riêng từng biến ở `analysis.byVariable`
   – ước lượng bằng `ai-training/training/calibrate_analysis.py`), tắt dần về khí hậu ở xa. Độ ẩm → điểm sương,
   tốc độ gió → u/v giữ hướng của nền, mưa = trung bình 6 giờ. Biến tầng cao (nếu có) giữ khí hậu.
2. **Mô phỏng**: điều chỉnh hiệu lực của từng tỉnh được trải ra lưới — đủ giá trị trong `perturbationRadiusKm`
   quanh tâm tỉnh (hoặc bán kính tương đương √(`areaKm2`/π) của từng tỉnh khi `perturbationRadiusFromArea: true`), tắt
   dần Gauss `perturbationLengthScaleKm` ra ngoài (riêng từng tham số ở `perturbationLengthScaleKmByParam`), tỉnh kề nhau không bị trộn
   (`perturbationBlendKm` 30 km) — rồi áp như **nhiễu điều kiện ban đầu** (tăng nhiệt giữ nguyên độ ẩm tương đối trừ
   khi chỉnh cả `humidity`; gió nhân u/v; mưa nhân; mây giới hạn 0–100). Cuộn song song bản đối chứng và bản nhiễu
   `⌈hours/6⌉` bước. Kết quả tại tỉnh = **baseline + (nhiễu − đối chứng)** (mưa, tốc độ gió: baseline × tỉ số
   nhiễu/đối chứng), lấy mẫu song tuyến tại lat/lon, nội suy tuyến tính từ bước 6 h về `stepHours`. Không có điều chỉnh
   nào → trả đúng baseline; giờ thiếu baseline → `null`.

## 5. Huấn luyện

Ở folder riêng [`ai-training/`](../ai-training/README.md): định nghĩa bài toán (mô phỏng cái gì, mô phỏng như thế nào,
thuật toán), tải / tiền xử lý ERA5, huấn luyện trên Colab / Kaggle (`ai-training/notebooks/train_colab.ipynb`), đánh giá,
export artifact và đăng ký vào `ai_model_versions`. Kiến trúc mạng mới (Swin U-Net…) thêm vào `models_impl/networks/`
(dùng chung cho cả hai bên), giữ giao diện của `EmulatorStepper` (`models_impl/emulator_core.py`) — `UNetEmulator` và
server không phải sửa.
