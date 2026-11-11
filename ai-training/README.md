# ai-training — Huấn luyện model AI của WeatherTwin

Folder riêng cho phần **huấn luyện** model AI (chạy trên Colab / Kaggle GPU hoặc máy local). `ai-engine/` chỉ **phục vụ**
model đã huấn luyện (FastAPI, cổng 8090) — xem `ai-engine/README.md`.

Phần dùng chung nằm ở `ai-engine/models_impl/` vì server phải dựng lại đúng mạng khi nạp model:
`emulator_core.py` (chuẩn hóa, ghép đầu vào, bước cuộn) và `networks/` (kiến trúc mạng: `unet.py`). Code ở đây tự thêm
`../ai-engine` vào `sys.path` (`training/common.py`), nên luôn giữ hai folder cạnh nhau như trong repo.

## 1. Bài toán

### 1.1 Mô phỏng cái gì

**Hệ thống thật**: khí quyển gần mặt đất trên Việt Nam và Biển Đông. **Digital twin** là bản sao số của trạng thái đó:
được đồng bộ từ dữ liệu thật, rồi "chạy thử kịch bản" (mô phỏng what-if) để xem thời tiết thay đổi thế nào.

**Phân vai (quyết định của người dùng)**: trang chủ (Bản đồ) và trang Dự báo là dự báo thời tiết chính, dùng dữ liệu
Open-Meteo, **không dùng AI**. Model AI **chỉ** phục vụ trang **Mô phỏng** (purpose `SIMULATION`); không có dự báo bằng AI.

| Thành phần | Giá trị hiện tại |
|---|---|
| Miền | 5–25°N, 100–120°E, lưới ERA5 0,25° (81 × 81 ô, ~28 km / ô) |
| Bước thời gian | 6 giờ (00/06/12/18 UTC); kết quả nội suy về từng giờ |
| Trạng thái `x_t` (7 biến bề mặt) | `t2m` nhiệt độ 2 m, `d2m` điểm sương 2 m (°C); `u10`, `v10` gió 10 m (m/s); `msl` khí áp mực biển (hPa); `tp` mưa (mm/h, trung bình 6 h); `tcc` mây tổng (%) |
| Tùy chọn tầng cao | `z`, `t`, `u`, `v`, `q` ở 850 / 500 hPa |
| Biến tĩnh `s` | mặt nạ đất / biển, độ cao địa hình |
| Dữ liệu huấn luyện | ERA5 (tái phân tích của ECMWF, Copernicus CDS) |

6 chỉ số của API / giao diện được suy ra từ trạng thái: `temp` ← `t2m`; `humidity` ← `t2m` + `d2m`; `windSpeed` ←
`u10`, `v10`; `pressure` ← `msl`; `precipitation` ← `tp`; `cloudCover` ← `tcc`.

### 1.2 Bài toán: mô phỏng what-if (Module 3, purpose `SIMULATION`)

> *"Nếu tại thời điểm t0, vùng R nóng hơn ΔT °C / ẩm hơn ΔRH % / mưa nhiều hơn p % / gió mạnh hơn q % / khí áp, mây
> thay đổi…, thì thời tiết trong H giờ tới ở các tỉnh sẽ khác dự báo bình thường thế nào?"*

- Vào: `t0`, `H` (≤ 168 h); vùng R = tỉnh / vùng khí hậu (B1–B4, N1–N3) / vùng vẽ (→ các tỉnh giao polygon); **baseline** =
  dự báo theo giờ đang có của các tỉnh (`hourly_forecasts`, Open-Meteo); điều chỉnh chung + điều chỉnh riêng từng vùng.
- Ra: chuỗi giờ 6 chỉ số của kịch bản tại từng tỉnh, hiển thị cạnh baseline.
- Đây là bài toán **phản thực tế** (không có "đáp án đúng") → đánh giá gián tiếp (mục 1.5).
- Ví dụ: Hà Nội đang 32 °C, đặt 25 °C → model mô phỏng khối khí lạnh lan theo gió, tan dần, làm đổi khí áp / gió / độ ẩm
  của vùng xung quanh; kết quả = baseline + (bản kịch bản − bản đối chứng).

### 1.3 Mô phỏng như thế nào

```
 baseline / quan trắc tại 34 tâm tỉnh
        │ (1) đồng hóa: Optimal Interpolation
        ▼
 trạng thái lưới x0 ──(2) áp điều chỉnh của vùng R──► x0' = x0 ⊕ δ
        │                                              │
        │ (3) cuộn emulator 6 h × ⌈H/6⌉ bước           │ (cùng emulator, cùng số bước)
        ▼                                              ▼
 bản đối chứng x_1 … x_K                         bản kịch bản x'_1 … x'_K
        └──────────────┬───────────────────────────────┘
                       ▼ (4) kết quả tại tỉnh p, thời điểm t
     y'_p(t) = baseline_p(t) + [x'(t) − x(t)] lấy tại tâm p       (nhiệt, ẩm, áp, mây: cộng)
     y'_p(t) = baseline_p(t) × x'(t) / x(t)                        (mưa, tốc độ gió: nhân)
     rồi nội suy từ bước 6 h về từng giờ
```

1. **Đồng hóa (đưa thực tế vào twin)**: nền = khí hậu (tháng × khung giờ) của `t0`; dị thường tại tâm các tỉnh = baseline −
   nền; trải ra lưới bằng OI (mục 1.4.2), xa trạm tắt dần về khí hậu.
2. **Điều chỉnh**: đủ giá trị trong bán kính 50 km quanh tâm tỉnh, tắt dần Gauss (150 km) ra ngoài, tỉnh kề nhau trộn trong
   30 km. Tăng nhiệt giữ nguyên độ ẩm tương đối (điểm sương tăng theo) trừ khi chỉnh cả độ ẩm; gió nhân `u`, `v`; mưa nhân;
   mây giới hạn 0–100.
3. **Cuộn song song** bản đối chứng (không điều chỉnh) và bản kịch bản bằng cùng một emulator.
4. **Lấy chênh lệch**: sai số hệ thống của model xuất hiện ở cả hai bản nên bị triệt tiêu. Baseline giữ độ chính xác của dự
   báo gốc; model chỉ đóng góp **phản ứng** của khí quyển với thay đổi: lan theo gió, tắt dần, tương tác giữa các biến
   (nóng hơn → áp thấp hơn, gió đổi…). Không điều chỉnh gì thì kết quả trùng đúng baseline.

Kiểu kịch bản hiện có: **cú sốc ban đầu** — thay đổi áp tại `t0`, sau đó khí quyển tự tiến triển (ảnh hưởng lan ra và yếu
dần). Kiểu "duy trì thay đổi suốt H giờ" chưa có (mục 1.6).

Cài đặt: `ai-engine/models_impl/unet_emulator.py` (tham số bước 1–2 nằm trong mục `export` của `configs/era5_vn.yaml`, được
ghi vào `model.json`).

### 1.4 Thuật toán

#### 1.4.1 Lõi dự đoán: emulator bước 6 giờ (thuật toán học máy chính)

```
x_{t+6h} = x_t + F_θ( x_t, x_{t−6h}, s, τ_t )            τ_t: sin/cos ngày trong năm, giờ trong ngày
```

- `F_θ` = **U-Net** (`ai-engine/models_impl/networks/unet.py`): mạng mã hóa – giải mã tích chập có nối tắt (skip),
  khối Conv3×3 → GroupNorm → SiLU, độ sâu 3, 32 kênh gốc. Vào 20 kênh (2 × 7 biến + 2 tĩnh + 4 thời gian), ra 7 kênh.
- **Dự đoán phần thay đổi** sau 6 h (residual) thay vì giá trị tuyệt đối; lớp cuối khởi tạo 0 nên lúc đầu mạng = giữ
  nguyên (persistence) và học dần phần thay đổi.
- **Chuẩn hóa** z-score theo biến (mưa biến đổi `log1p` trước), thống kê chỉ tính trên tập train.
- **Cuộn tự hồi quy**: đầu ra làm đầu vào bước sau (72 h = 12 bước).
- **Huấn luyện**: loss MSE trên phần thay đổi đã chuẩn hóa (có trọng số theo biến); AdamW, cosine LR + warmup, AMP, cắt
  gradient, early stopping. `rollout_steps` 2–4 (loss cộng qua nhiều bước cuộn) giúp giảm trôi khi cuộn dài; hiện phải
  train từ đầu, tinh chỉnh tiếp từ model 1 bước cần thêm tùy chọn `--init-from` (chưa có).
- **Chia dữ liệu theo thời gian** (không trộn): train 2010–2021, val 2022, test 2023–2024 (`configs/era5_vn.yaml`).

#### 1.4.2 Đồng hóa: Optimal Interpolation (OI)

```
x_a = x_b + K (y − H x_b),   K = B Hᵀ (H B Hᵀ + R)⁻¹,   B_ij = exp(−d_ij² / 2L²),  L = 250 km,  R = 0,1 · I
```
`x_b` nền khí hậu, `y` giá trị tại 34 tâm tỉnh, `H` lấy giá trị lưới tại tâm tỉnh, `d_ij` khoảng cách (km), `R` nhiễu
quan trắc (`analysis.noise`). Cài đặt: `gaussian_analysis` trong `ai-engine/models_impl/emulator_core.py`.
Đơn giản, ổn định, đủ cho đồ án; nâng cấp có thể là 3D-Var / Ensemble Kalman Filter (không cần cho đồ án).

#### 1.4.3 Mô hình so sánh trong báo cáo

| Mô hình | Vai trò |
|---|---|
| Persistence (giữ nguyên trạng thái) | Mốc tối thiểu phải thắng |
| Climatology (trung bình khí hậu) | Mốc cho hạn dài |
| **U-Net** | Mô hình chính (đã có) |
| Swin U-Net | Bản nâng cấp để so sánh (chưa có): thêm vào `ai-engine/models_impl/networks/`, giữ giao diện vào / ra của U-Net |

Không chọn: GraphCast / Pangu-Weather / FourCastNet (model toàn cầu, cần hàng trăm ngày GPU); diffusion (GenCast,
CorrDiff: tốn tài nguyên, chạy chậm); LSTM theo từng điểm (không mô phỏng được lan truyền theo không gian); ConvLSTM
(chậm, hợp dự báo 0–6 h hơn).

### 1.5 Đánh giá

- **Emulator chạy đúng như thật khi không điều chỉnh** (chỉ để chứng minh mô phỏng đáng tin, không phải tính năng dự báo):
  RMSE / MAE theo từng biến × hạn 6–72 h trên tập test, so với persistence và climatology (`training.rollout`); chấm thêm
  tại 34 tâm tỉnh với dữ liệu Open-Meteo Archive. Tối thiểu phải thắng persistence ở mọi hạn.
- **Mô phỏng what-if** (không có đáp án), đánh giá gián tiếp:
  1. Kỹ năng dự báo của emulator ở trên là cơ sở tin cậy cho phản ứng của nó.
  2. Kiểm tra hợp lý vật lý: không điều chỉnh → trùng baseline; tại `t0` thay đổi đúng bằng giá trị nhập; ảnh hưởng lan theo
     hướng gió và yếu dần theo thời gian; độ ẩm 0–100, mưa ≥ 0.
  3. Độ nhạy: +1 °C và +2 °C cho phản ứng gần tỉ lệ khi thay đổi nhỏ.

Lưu ý khi viết báo cáo: "quan trắc" trong hệ thống (`observed_weather_history`) là dữ liệu **Open-Meteo Archive** (tái phân
tích dựa trên ERA5), không phải số đo của trạm khí tượng.

### 1.6 Điểm còn mở (chờ quyết định)

1. **Mở rộng miền** trước khi tải ERA5: biên Bắc chỉ cách điểm cực Bắc Việt Nam ~1,6°, biên Tây ~2° → sai số từ mép miền
   lan vào sau 1–2 ngày, dự báo 48–72 h bị ảnh hưởng (mô phỏng what-if ít bị vì hai bản chung mép miền rồi lấy chênh lệch).
   Đề xuất 0–35°N, 90–130°E (dữ liệu tăng ~3,5 lần, GPU T4 vẫn đủ). Đổi bằng `--area` của `download_era5`.
2. **Kiểu kịch bản "duy trì suốt H giờ"** (áp lại thay đổi ở mỗi bước cuộn) bên cạnh "cú sốc ban đầu".
3. **Bản đồ ban đầu từ phân tích GFS** (NOAA, 0,25°, 6 giờ / lần) thay cho khí hậu + nội suy từ 34 tỉnh: twin đồng bộ với
   thời tiết thật nên thay đổi lan theo gió thật của hôm đó (thuộc hướng "trạng thái sống" từng được hoãn).
4. **Trả và hiển thị bản đồ thay đổi** (lưới, theo từng giờ) + kết quả cả 34 tỉnh, nhập "đặt giá trị" (vd. 25 °C) bên
   cạnh "tăng / giảm", áp thay đổi theo đúng ranh giới tỉnh (đổi giao diện trang Mô phỏng: cần người dùng duyệt).
5. **Ensemble** (10–20 bản nhiễu nhỏ) để có khoảng tin cậy — tùy chọn.

## 2. Thư mục

| Đường dẫn | Nội dung |
|---|---|
| `configs/` | `era5_vn.yaml` (cấu hình chính), `smoke.yaml` (thử nhanh trên dữ liệu tổng hợp) |
| `training/data/` | `download_era5.py`, `preprocess_era5.py`, `backfill_openmeteo_archive.py`, `export_mongo.py`, `provinces.py` |
| `training/datasets/` | `gridded.py` (kho lưới 6 h dạng memmap), `stations.py` (dữ liệu theo tỉnh), `synthetic.py` |
| `training/` | `train.py`, `rollout.py` (đánh giá cuộn), `export.py` (xuất artifact), `register_model.py` (đăng ký DRAFT), `common.py` |
| `notebooks/` | `train_colab.ipynb`: các bước mục 4 cho Colab / Kaggle |
| `tests/` | pytest: script dữ liệu, smoke train → export → đăng ký → ai-engine phục vụ |
| `data/`, `runs/` | dữ liệu và kết quả huấn luyện (gitignore) |

Mọi đường dẫn tương đối trong cấu hình / tham số tính từ `ai-training/`; chạy lệnh `python -m training.…` khi đứng ở
`ai-training/`.

## 3. Cài đặt và test (máy local)

Dùng chung venv của ai-engine (đã có server + pytest), thêm phụ thuộc huấn luyện:
```powershell
cd ai-training
..\ai-engine\.venv\Scripts\python -m pip install --no-cache-dir -r requirements-train.txt
..\ai-engine\.venv\Scripts\python -m pytest            # dùng Mongo local, DB tạm wt_ai_training_test_* (tự xóa)
..\ai-engine\.venv\Scripts\python -m training.train --config configs/smoke.yaml   # thử nhanh trên CPU
```
GPU máy dự án (RTX 3050 4 GB) chỉ đủ thử nhỏ (`batch_size` 4–8, `base_channels` 24); huấn luyện thật chạy Colab / Kaggle.

## 4. Huấn luyện (Colab / Kaggle, GPU)

Notebook sẵn: `notebooks/train_colab.ipynb`. Các bước:

**Bước 0 – môi trường** (Colab: Runtime → GPU T4; Kaggle: Accelerator GPU T4 / P100, bật Internet):
```bash
from google.colab import drive; drive.mount('/content/drive')       # lưu dữ liệu / artifact lâu dài trên Drive
!git clone https://github.com/DATN-D22-PTIT/Back_End.git            # repo private: dùng token qua Colab Secrets
%cd /content/Back_End/ai-training
!pip install -q -r requirements-train.txt                           # torch có sẵn, không cài đè
!python -m training.train --config configs/smoke.yaml               # kiểm tra nhanh trên dữ liệu tổng hợp
```
**Bước 1 – tài khoản CDS**: đăng ký https://cds.climate.copernicus.eu, chấp nhận giấy phép "ERA5 hourly data on single
levels" (+ "pressure levels" nếu dùng), tạo `~/.cdsapirc`:
```bash
!printf "url: https://cds.climate.copernicus.eu/api\nkey: <TOKEN>\n" > ~/.cdsapirc
```
**Bước 2 – tải ERA5** (theo tháng, chạy lại được; đặt `--out-dir` trên Drive):
```bash
!python -m training.data.download_era5 --years 2010-2024 --out-dir /content/drive/MyDrive/wt/era5_raw --static
#   thêm tầng cao: --pressure-levels 850,500 ; lưới thô hơn (nhẹ 4 lần): --grid 0.5 ; miền khác: --area N,W,S,E ;
#   xem request: --dry-run
```
Ước lượng: lưới 0,25° (81×81), 7 biến theo giờ ≈ 50–140 MB/tháng (≈ 10–25 GB cho 15 năm); hàng đợi CDS có thể mất vài
phút tới vài giờ mỗi request — nên bắt đầu với 2015–2024 (khi đó sửa `data.split`).

**Bước 3 – tiền xử lý** thành kho 6 giờ (float32: ≈ 0,27 GB/năm cho 7 biến bề mặt trên lưới 81×81; thêm tầng 850/500 hPa ≈ 0,65 GB/năm):
```bash
!python -m training.data.preprocess_era5 --raw-dir /content/drive/MyDrive/wt/era5_raw --out-dir data/era5_vn_6h
```
Lưu trữ: dữ liệu thô, bản sao kho, run, artifact để trên Google Drive (lâu dài); khi tiền xử lý và train, kho phải nằm
trên ổ cục bộ của Colab (Drive gắn qua mạng, truy cập ngẫu nhiên rất chậm) — notebook tự chép qua lại.

**Bước 4 – huấn luyện**: sửa `data.store`, `data.split` trong `configs/era5_vn.yaml` rồi:
```bash
!python -m training.train --config configs/era5_vn.yaml --out-dir /content/drive/MyDrive/wt/runs/unet-v1
#   ngắt giữa chừng: thêm --resume
```
Ra: `last.pt` / `best.pt`, `metrics.json` (RMSE / MAE 6 h theo 6 chỉ số, so với persistence), `history.json`.

**Bước 5 – đánh giá cuộn** 6–72 h so với persistence và khí hậu (thêm `--obs-parquet data/openmeteo_archive` để chấm tại
tâm 34 tỉnh):
```bash
!python -m training.rollout --run /content/drive/MyDrive/wt/runs/unet-v1 --steps 12
```
**Bước 6 – export** (tự kiểm tra bằng `UNetEmulator` của ai-engine), rồi ghi chỉ số 24/48/72 h vào manifest:
```bash
!python -m training.export --run /content/drive/MyDrive/wt/runs/unet-v1 --out /content/drive/MyDrive/wt/artifacts/weathertwin-unet-1.0.0
!python -m training.rollout --artifact /content/drive/MyDrive/wt/artifacts/weathertwin-unet-1.0.0 --store data/era5_vn_6h --range 2023-01-01 2024-12-31T18:00:00 --update-artifact
```
**Bước 7 – đưa lên server**: tải thư mục artifact về, chép vào `ai-engine/artifacts/weathertwin-unet-1.0.0` trên máy chạy
ai-engine; cài torch (CPU là đủ cho lưới 81×81).
**Bước 8 – đăng ký** (DRAFT, không tự triển khai), trên máy chạy ai-engine:
```powershell
cd ai-training
..\ai-engine\.venv\Scripts\python -m training.register_model --artifact ../ai-engine/artifacts/weathertwin-unet-1.0.0 --version 1.0.0 --purpose SIMULATION --name WeatherTwin-Net --changelog "U-Net ERA5 2010-2021"
```
(`--mongo-uri` hoặc biến `WEATHER_MONGODB_URI` nếu Mongo không ở localhost; purpose chỉ có `SIMULATION`.)
**Bước 9 – triển khai**: trang "Dữ liệu & AI" → "Model AI" (ADMIN) chuyển `TESTING` rồi `DEPLOYED`; simulation-service
gọi `POST /v1/models/reload`, `GET http://localhost:8090/health` thấy id model trong `loadedModels`, trang Mô phỏng hết báo
"chưa có model".

## 5. Dữ liệu cấp tỉnh (đánh giá tại 34 tỉnh)

- `python -m training.data.backfill_openmeteo_archive --start-year 2015 --end-year 2025 [--regions 01,79] [--to-mongo]`:
  Open-Meteo Archive cho 34 tâm tỉnh (Mongo `administrative_boundaries` hoặc `database/mongodb/data/provinces-34.geojson`),
  đúng 20 biến / tên trường / đơn vị như service2 (gió m/s, `pressure` = mực biển, `metricsVersion` 2, kèm `cloudBase`,
  `thunderRisk`), ra `data/openmeteo_archive/<tỉnh>/<năm>.parquet`. Giới hạn lượt có trọng số theo giờ / ngày, thử lại khi
  429/5xx. `--to-mongo` ghi `observed_weather_history` (`meta.sourceCode = OPEN_METEO_ARCHIVE`), xóa đúng khoảng trước
  khi ghi, **không bao giờ ghi 3 ngày gần nhất** (service2 quản lý). Tốn hạn mức Open-Meteo của cả hệ thống: tính trước.
- `python -m training.data.export_mongo --what observations forecast-archive --from 2025-01-01 --out data/export`:
  `observed_weather_history` và `forecast_archive` (dạng dài: `issuedAt`, `validTime`, `leadHours`) ra parquet.
- `training/datasets/stations.py`: gộp parquet, khối giờ đều (T, tỉnh, chỉ số), `ProvinceWindowDataset` (48 h lịch sử
  → 72 h tương lai) cho phân tích theo tỉnh.

## 6. Thêm kiến trúc mới (Swin U-Net, ConvLSTM…)

1. Thêm lớp vào `ai-engine/models_impl/networks/` (cùng giao diện: vào `(B, in_channels, H, W)`, ra phần thay đổi 6 h
   `(B, out_channels, H, W)`, H / W bất kỳ).
2. Cho `training/train.py` chọn lớp theo cấu hình và ghi `architecture.entrypoint` tương ứng (vd.
   `models_impl.networks.swin_unet:SwinUNet`) — `UNetEmulator` và server không phải sửa.
3. So sánh với U-Net bằng `training.rollout` trên cùng tập test.
