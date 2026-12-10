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
| Vùng tính toán | 0–35°N, 90–130°E, lưới ERA5 0,25° (141 × 161 ô, ~28 km / ô): Việt Nam + **vùng đệm** (không khí lạnh từ phía Bắc, bão từ Tây Thái Bình Dương, gió mùa Tây Nam) |
| Vùng quan tâm | **Lãnh thổ Việt Nam** (462 ô có tâm trong ranh giới 34 tỉnh, gồm cả đảo): mọi điểm số / kết quả chỉ tính ở đây |
| Bước thời gian | 6 giờ (00/06/12/18 UTC); kết quả nội suy về từng giờ |
| Trạng thái `x_t` (7 biến bề mặt) | `t2m` nhiệt độ 2 m, `d2m` điểm sương 2 m (°C); `u10`, `v10` gió 10 m (m/s); `msl` khí áp mực biển (hPa); `tp` mưa (mm/h, trung bình 6 h); `tcc` mây tổng (%) |
| Tùy chọn tầng cao | `z`, `t`, `u`, `v`, `q` ở 850 / 500 hPa |
| Biến tĩnh `s` | mặt nạ đất / biển, độ cao địa hình |
| Dữ liệu huấn luyện | ERA5 (tái phân tích của ECMWF; tải từ Copernicus CDS hoặc bản sao công khai ARCO-ERA5 trên Google Cloud) |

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

Hai kiểu kịch bản (`mode`): **cú sốc ban đầu** (`SHOCK`, mặc định) — thay đổi áp tại `t0`, sau đó khí quyển tự tiến triển
(ảnh hưởng lan ra và yếu dần); **duy trì suốt H giờ** (`SUSTAINED`, 8/12) — sau mỗi bước cuộn, **chỉ số được điều chỉnh** của bản
kịch bản được kéo về (bản đối chứng + thay đổi) theo trọng số phủ của vùng điều chỉnh (1 trong lõi, tắt dần ra ngoài); các chỉ
số khác và ngoài vùng do model tự tính (trước 10/12 mọi biến bề mặt đều bị giữ nên chỉ số khác luôn trùng dự báo gốc). simulation-service gửi đủ 34 tỉnh (chỉ tỉnh của kịch bản bị điều chỉnh) nên có kết quả cho mọi tỉnh;
chỉ tỉnh có điều chỉnh khác 0 được trải ra lưới (9/12), tỉnh không điều chỉnh không "chặn" vùng điều chỉnh – đúng như lúc hiệu
chỉnh tham số (bước 6b).

Cài đặt: `ai-engine/models_impl/unet_emulator.py` (tham số bước 1–2 nằm trong mục `export` của `configs/era5_vn.yaml`, được
ghi vào `model.json`).

### 1.4 Thuật toán

#### 1.4.1 Lõi dự đoán: emulator bước 6 giờ (thuật toán học máy chính)

```
x_{t+6h} = x_t + F_θ( x_t, x_{t−6h}, s, τ_t )            τ_t: sin/cos ngày trong năm, giờ trong ngày
```

- `F_θ` = một trong 4 kiến trúc thi đấu ở mục 1.4.3 (chọn bằng số liệu, `ai-engine/models_impl/networks/`). Vào
  2 × C biến + 2 tĩnh + 4 thời gian (C = 7 biến bề mặt, 17 nếu có tầng 850 / 500 hPa → 40 kênh), ra C kênh.
- **Dự đoán phần thay đổi** sau 6 h (residual) thay vì giá trị tuyệt đối; lớp cuối khởi tạo 0 nên lúc đầu mạng = giữ
  nguyên (persistence) và học dần phần thay đổi.
- **Chuẩn hóa** z-score theo biến (mưa biến đổi `log1p` trước), thống kê chỉ tính trên tập train.
- **Cuộn tự hồi quy**: đầu ra làm đầu vào bước sau (72 h = 12 bước).
- **Huấn luyện**: loss MSE trên phần thay đổi đã chuẩn hóa (có trọng số theo biến); AdamW, cosine LR + warmup, AMP, cắt
  gradient, early stopping. Hai giai đoạn: (1) học 1 bước; (2) tinh chỉnh cuộn 3 bước (`--init-from` best.pt giai đoạn 1,
  loss cộng qua các bước) để giảm trôi khi cuộn dài.
- **Chọn bản tốt nhất / dừng sớm** theo sai số khi **cuộn 12 bước** trên val, chỉ tính các hạn 24–72 h
  (`train.select_by: rollout`) – đúng thứ dùng khi mô phỏng, không theo sai số 6 h.
- **Chia dữ liệu theo thời gian** (không trộn): train 2010–2021, val 2022, test 2023–2024 (`configs/era5_vn.yaml`).

#### 1.4.2 Đồng hóa: Optimal Interpolation (OI)

```
x_a = x_b + K (y − H x_b),   K = B Hᵀ (H B Hᵀ + R)⁻¹,   B_ij = exp(−d_ij² / 2L²),  L = 250 km,  R = 0,1 · I
```
`x_b` nền khí hậu, `y` giá trị tại 34 tâm tỉnh, `H` lấy giá trị lưới tại tâm tỉnh, `d_ij` khoảng cách (km), `R` nhiễu
quan trắc (`analysis.noise`). Cài đặt: `gaussian_analysis` trong `ai-engine/models_impl/emulator_core.py`.
Đơn giản, ổn định, đủ cho đồ án; nâng cấp có thể là 3D-Var / Ensemble Kalman Filter (không cần cho đồ án).

#### 1.4.3 Các model thi đấu (chọn model chính bằng số liệu, mục 1.7)

| Họ | Model | File cấu hình | Ghi chú |
|---|---|---|---|
| Mốc tối thiểu | Persistence (giữ nguyên trạng thái), Climatology (trung bình khí hậu) | – | Không train; model nào không thắng thì loại |
| CNN | **U-Net** (Ronneberger 2015) | `configs/unet.yaml` | Mã hóa – giải mã tích chập có nối tắt |
| Hồi quy (RNN) | **ConvLSTM** (Shi 2015) | `configs/convlstm.yaml` | LSTM dùng tích chập, nhớ chuỗi [t−6 h, t]; train "nhẹ" (2 seed) |
| Lai CNN + Transformer | **U-Net + attention** | `configs/unet_attn.yaml` | Vài khối Transformer ở tầng đáy, nhìn được cả vùng |
| Transformer | **Swin U-Net** (Liu 2021, Cao 2021) | `configs/swin_unet.yaml` | Self-attention trong cửa sổ trượt, hình chữ U |

Không chọn: GraphCast / Pangu-Weather / FourCastNet (model toàn cầu, cần hàng trăm ngày GPU); diffusion (GenCast,
CorrDiff: tốn tài nguyên, chạy chậm); LSTM theo từng điểm (không mô phỏng được lan truyền theo không gian).

### 1.5 Đánh giá

- **Emulator chạy đúng như thật khi không điều chỉnh** (chỉ để chứng minh mô phỏng đáng tin, không phải tính năng dự báo):
  `training.rollout` chấm trong **lãnh thổ Việt Nam** (và cả vùng tính toán): RMSE 6 chỉ số theo hạn 6–168 h, **ACC**
  (tương quan dị thường so với khí hậu) từng biến, **CSI / POD / FAR** của mưa ở ngưỡng 0,1 / 0,5 / 2 mm/h, thời gian một
  bước; so với persistence và climatology; chấm thêm tại 34 tâm tỉnh với dữ liệu Open-Meteo Archive (`--obs-parquet`).
- **Mô phỏng what-if** (không có đáp án), đánh giá gián tiếp:
  1. Kỹ năng dự báo của emulator ở trên là cơ sở tin cậy cho phản ứng của nó.
  2. Kiểm tra hợp lý vật lý: không điều chỉnh → trùng baseline; tại `t0` thay đổi đúng bằng giá trị nhập; ảnh hưởng lan theo
     hướng gió và yếu dần theo thời gian; độ ẩm 0–100, mưa ≥ 0.
  3. Độ nhạy: +1 °C và +2 °C cho phản ứng gần tỉ lệ khi thay đổi nhỏ.

Lưu ý khi viết báo cáo: "quan trắc" trong hệ thống (`observed_weather_history`) là dữ liệu **Open-Meteo Archive** (tái phân
tích dựa trên ERA5), không phải số đo của trạm khí tượng.

### 1.6 Điểm còn mở (chờ quyết định)

1. (Đã chốt 2026-11-11) Vùng tính toán mở rộng 0–35°N, 90–130°E + tầng 850 / 500 hPa; tính cần thiết chứng minh bằng thí
   nghiệm kích thước vùng ở mục 1.7.
2. (Đã làm 8/12) Kiểu kịch bản "duy trì suốt H giờ" (`mode: SUSTAINED`) bên cạnh "cú sốc ban đầu" (mục 1.3).
3. (Đã làm 10/12 cho **đợt đã qua**, dùng ERA5 – mục 4 "Mô phỏng trên đợt thời tiết có thật") **Bản đồ ban đầu từ phân tích GFS** (NOAA, 0,25°, 6 giờ / lần) thay cho khí hậu + nội suy từ 34 tỉnh: twin đồng bộ với
   thời tiết thật nên thay đổi lan theo gió thật của hôm đó (thuộc hướng "trạng thái sống" từng được hoãn).
4. **Trả và hiển thị bản đồ thay đổi** (lưới, theo từng giờ) (kết quả cả 34 tỉnh: đã làm 8/12), nhập "đặt giá trị" (vd. 25 °C) bên
   cạnh "tăng / giảm", áp thay đổi theo đúng ranh giới tỉnh (đổi giao diện trang Mô phỏng: cần người dùng duyệt).
5. **Ensemble** (10–20 bản nhiễu nhỏ) để có khoảng tin cậy — tùy chọn.

### 1.7 Quy trình so sánh và chọn model (chương Thực nghiệm)

**Luật công bằng**: cùng dữ liệu, cùng cách chia (train 2010–2021 / val 2022 / test 2023–2024), cùng đầu vào, loss, hai
giai đoạn train; **cùng ngân sách dò thông số** (Optuna TPE, `training.sweep`, train ngắn trên 2018–2021); chọn trên **val**,
**test chỉ dùng một lần** để báo kết quả; mỗi model **3 seed** (ConvLSTM 2), báo mean ± std.

**Tiêu chí**: độ chính xác (RMSE theo hạn, ACC, CSI mưa), ổn định khi cuộn 7 ngày, chi phí (tham số, thời gian train, thời
gian một bước mô phỏng, bộ nhớ GPU).

**Cách chọn** (`training.benchmark report`): model có tỉ số RMSE model / RMSE persistence (6 chỉ số, 24–72 h, Việt Nam, val)
thấp nhất; model khác nằm trong khoảng mean + std của model đứng đầu coi như ngang nhau → chọn model ít tham số hơn.
Sau đó ablation trên model thắng (bỏ đầu vào t−6 h, bỏ tầng cao, bỏ giai đoạn 2) nếu còn thời gian GPU.

**Thí nghiệm kích thước vùng**: `configs/unet_narrow.yaml` = U-Net cùng thông số nhưng vùng hẹp 5–25°N, 100–120°E (cắt từ
cùng kho, không tải thêm). So với `configs/unet.yaml` trên **cùng các ô trong lãnh thổ Việt Nam**: bảng RMSE theo hạn + bản
đồ "RMSE vùng hẹp − vùng đầy đủ" ở 72 h (kỳ vọng: sai số vùng hẹp tăng nhanh theo hạn, dồn về mép Bắc / Tây).

**Kết quả** (`<root>/report/`): `results.md` (6 bảng cho báo cáo), `results.json`, hình `rmse_<chỉ số>.png`, `acc_t2m.png`,
`cost_vs_skill.png`, `domain_rmse_unet_narrow.png`, `domain_map_unet_narrow.png`; `results.json` → `winnerRun` = run tốt
nhất của model thắng để export.

## 2. Thư mục

| Đường dẫn | Nội dung |
|---|---|
| `configs/` | `era5_vn.yaml` (cấu hình gốc), `unet.yaml`, `unet_attn.yaml`, `swin_unet.yaml`, `convlstm.yaml` (4 model thi đấu), `unet_narrow.yaml` (thí nghiệm vùng hẹp), `smoke.yaml` (thử nhanh trên dữ liệu tổng hợp) |
| `training/data/` | `download_era5.py` (CDS), `download_arco.py` (ARCO-ERA5, không cần tài khoản), `preprocess_era5.py`, `backfill_openmeteo_archive.py`, `export_mongo.py`, `provinces.py` |
| `training/datasets/` | `gridded.py` (kho lưới 6 h dạng memmap), `stations.py` (dữ liệu theo tỉnh), `synthetic.py` |
| `training/` | `train.py`, `rollout.py` (đánh giá cuộn), `sweep.py` (dò thông số Optuna), `benchmark.py` (đợt so sánh + báo cáo chọn model), `export.py` (xuất artifact), `register_model.py` (đăng ký DRAFT), `common.py` |
| `notebooks/` | `train_colab.ipynb`: các bước mục 4 cho Colab / Kaggle |
| `tests/` | pytest: script dữ liệu, 4 kiến trúc, cắt vùng, mặt nạ Việt Nam, tinh chỉnh nhiều bước, dò → so sánh → báo cáo, smoke train → export → đăng ký → ai-engine phục vụ |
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
!python -m training.data.download_era5 --years 2010-2024 --pressure-levels 850,500 --out-dir /content/drive/MyDrive/wt/era5_raw --static
#   vùng mặc định = vùng tính toán 0-35°N, 90-130°E (--area N,W,S,E để đổi) ; xem request: --dry-run
```
Ước lượng (141×161 ô): dữ liệu thô vài chục GB cho 15 năm (Drive đủ chỗ); hàng đợi CDS có thể mất vài phút tới vài giờ
mỗi request — chạy lại được, tháng đã tải thì bỏ qua.

**Phương án dự phòng – không cần tài khoản CDS: ARCO-ERA5** (cùng dữ liệu ERA5 0,25° theo giờ, Google để công khai ở
`gs://gcp-public-data-arco-era5`, đọc ẩn danh, có tới 06/2026). `download_arco` ghi ra **đúng bố cục và tên biến** của
`download_era5` nên bước 3 trở đi giữ nguyên:
```bash
!python -m training.data.download_arco --years 2018-2023 --out-dir /content/drive/MyDrive/wt/era5_raw --static
!python -m training.data.download_arco --years 2018-2023 --pressure-levels 850,500 --out-dir /content/drive/MyDrive/wt/era5_raw
#   --dry-run: in dung lượng phải đọc ước tính ; --workers: số luồng đọc song song (mặc định 8)
```
Kho ARCO chia khối **toàn cầu, mỗi giờ một khối** nên lấy vùng nhỏ vẫn phải đọc nguyên khối: bề mặt ~4 GB phải đọc / tháng
(chỉ lấy mốc 00/06/12/18 UTC, riêng mưa lấy đủ 24 giờ để tính trung bình 6 giờ); tầng cao gộp 37 mực trong một khối
(~150 MB) nên ~60 GB / tháng. Chạy trên Colab / Kaggle (mạng Google nhanh); ở mạng gia đình đo được ~40 s / ngày bề mặt và
~4 phút / khối tầng cao — không thực tế cho tầng cao.

**Bước 3 – tiền xử lý** thành kho 6 giờ (float32, lưới 141×161: ≈ 0,93 GB/năm cho 7 biến bề mặt; thêm tầng 850 / 500 hPa
≈ 2,26 GB/năm → khoảng 34 GB cho 15 năm):
```bash
!python -m training.data.preprocess_era5 --raw-dir /content/drive/MyDrive/wt/era5_raw --out-dir data/era5_vn_6h
```
Lưu trữ: dữ liệu thô, bản sao kho, run, artifact để trên Google Drive (lâu dài); khi tiền xử lý và train, kho phải nằm
trên ổ cục bộ của Colab (Drive gắn qua mạng, truy cập ngẫu nhiên rất chậm) — notebook tự chép qua lại.

**Bước 4 – dò thông số** từng model (cùng ngân sách; chạy lại để tiếp tục khi Colab ngắt), `$WT` = thư mục trên Drive:
```bash
!python -m training.sweep --config configs/unet.yaml --trials 12 --epochs 8 --train-range 2018-01-01 2021-12-31T18:00:00 --out $WT/sweep/unet
#   tương tự unet_attn, swin_unet (12 lượt), convlstm (6 lượt: train "nhẹ")
```
**Bước 5 – đợt so sánh**: mỗi model × seed: giai đoạn 1 → giai đoạn 2 (cuộn 3 bước) → đánh giá val + test 7 ngày:
```bash
!python -m training.benchmark run --configs configs/unet.yaml configs/unet_attn.yaml configs/swin_unet.yaml configs/convlstm.yaml configs/unet_narrow.yaml --seeds 1 2 3 --sweep-root $WT/sweep --root $WT/benchmark
!python -m training.benchmark report --root $WT/benchmark      # bảng + hình + model được chọn
#   hết bộ nhớ GPU: thêm --set train.batch_size=8 ; train một model riêng: python -m training.train --config configs/<model>.yaml
```
**Bước 6 – export model thắng** (`winnerRun` trong `report/results.json`; tự kiểm tra bằng `UNetEmulator` của ai-engine), rồi
ghi chỉ số 24/48/72 h vào manifest:
```bash
!python -m training.export --run <winnerRun> --out $WT/artifacts/weathertwin-1.0.0
!python -m training.rollout --artifact $WT/artifacts/weathertwin-1.0.0 --store data/era5_vn_6h --split test --update-artifact
```
**Bước 6b – hiệu chỉnh tham số đồng hóa / vùng điều chỉnh** (không train lại; CPU đủ, đọc tuần tự cả kho):
Hollingsworth–Lönnberg trên train → kiểm chứng chéo bỏ-một-tỉnh trên val → kiểm tra Desroziers; chi tiết phương pháp ở
docstring `training/calibrate_analysis.py`. Ra `calibration.json`, `report.md`, `correlation.png`, `cv.png`.
```bash
!python -m training.calibrate_analysis run --config configs/era5_vn.yaml --store $WT/era5_vn_6h --out $WT/calibration
# trên máy chạy ai-engine: ghi mục analysis / simulation vào model.json (rồi khởi động lại ai-engine)
python -m training.calibrate_analysis apply --calibration <calibration.json> --artifacts ../ai-engine/artifacts/weathertwin-unet-1.0.0
```
Kiểm chứng mô phỏng (không điều chỉnh = baseline, tỉ lệ +1 / +2 °C, lan truyền, độ nhạy L × 0,5 / 1 / 2), chạy local với
baseline thật trong Mongo (chỉ đọc): `..\ai-engine\.venv\Scripts\python -m training.simulation_checks --artifact
../ai-engine/artifacts/weathertwin-unet-1.0.0 --region 01 [--mode SHOCK|SUSTAINED] --out runs/simulation_checks`.
Kết quả U-Net 9/12 (baseline `hourly_forecasts` bắt đầu 2026-12-07 18:00 UTC, 34 tỉnh, chỉ Hà Nội thuộc kịch bản +2 °C; một
lần chạy, một thời điểm bắt đầu – không phải thống kê), hiệu ứng nhiệt độ tại Hà Nội ở +6 / +12 / +24 / +48 / +72 h:
- không điều chỉnh: sai khác tối đa với baseline 0 (cả hai cách áp);
- `SHOCK`: +1,04 / +0,10 / +0,45 / +0,31 / +0,14 °C; tỉ lệ (+2) / (+1) 1,96 / 1,67 / 2,05 / 2,07 / 2,0; 4 tỉnh lân cận
  (42–82 km) cùng độ lớn;
- `SUSTAINED`: +2,00 ở mọi hạn tại Hà Nội; lân cận +1,88…+1,99 (giảm theo khoảng cách); tỉ lệ (+2) / (+1) đúng 2,0.
- `SUSTAINED` sau khi chỉ giữ chỉ số được điều chỉnh (10/12, baseline bắt đầu 2026-12-09 18:00 UTC, một lần chạy): nhiệt độ Hà Nội
  vẫn +2,00 ở mọi hạn, lân cận +1,89…+1,99; chỉ số khác tại Hà Nội ở +6 / +12 / +24 / +48 h: độ ẩm −3,9 / −4,3 / −7,8 / −8,7 %,
  gió +0,20 / +0,26 / +0,30 / +0,27 m/s, áp suất −0,22 / −0,14 / −0,02 / +0,21 hPa. `SHOCK` không đổi.
Báo cáo: `runs/simulation_checks_unet_{shock,sustained}/` (không commit).

**Thí nghiệm: cập nhật dự báo theo số đo hiện tại** (`training/nudge_eval.py`, 10/12) – câu hỏi: khi số đo tại một tỉnh lệch dự
báo, cho U-Net tính lại (`SHOCK`, nhiệt độ = đo − dự báo) thì 24 giờ tới có sát thực tế hơn không. Dự báo gốc = `forecast_archive`
(20/10–9/12/2026), thực tế = `observed_weather_history` (**Open-Meteo Archive, không phải trạm đo**, có thể gần dự báo gốc hơn
ngoài đời). Cách so và chỉ số chính (dự báo mới phát hành, hạn 1–6 h và 7–24 h) chốt trước khi chạy. MAE nhiệt độ tại tỉnh có số đo
(°C), trong ngoặc là hiệu so với dự báo gốc và khoảng tin cậy 95% (bootstrap theo ngày phát hành):

| Tuổi dự báo, hạn | Mẫu / đợt / ngày | Dự báo gốc | U-Net | Giữ nguyên độ lệch | Độ lệch nhạt dần exp(−t/τ) |
|---|---|---|---|---|---|
| **1 h, 1–6 h** | 814 / 24 / 13 | 0,495 | 0,447 (−0,047 [−0,097; +0,006]) | 0,498 (+0,003 [−0,054; +0,069]) | **0,422** (−0,073 [−0,111; −0,035]) |
| **1 h, 7–24 h** | 814 / 24 / 13 | 0,536 | 0,547 (+0,011 [−0,007; +0,032]) | 0,663 (+0,126 [+0,082; +0,175]) | 0,534 (−0,003 [−0,012; +0,008]) |
| 12 h, 1–6 h | 712 / 21 / 13 | 0,598 | 0,506 (−0,091 [−0,119; −0,067]) | 0,547 (−0,050 [−0,082; −0,023]) | **0,496** (−0,102 [−0,129; −0,079]) |
| 12 h, 7–24 h | 678 / – / – | 0,640 | 0,629 (−0,011 [−0,036; +0,008]) | 0,744 (+0,104 [+0,051; +0,155]) | **0,622** (−0,018 [−0,032; −0,006]) |
| 24 h, 1–6 h | 644 / 19 / 11 | 0,660 | 0,554 (−0,106 [−0,141; −0,068]) | 0,608 (−0,052 [−0,090; −0,010]) | **0,530** (−0,130 [−0,156; −0,109]) |
| 24 h, 7–24 h | 644 / 19 / 11 | 0,692 | 0,684 (−0,008 [−0,038; +0,024]) | 0,821 (+0,129 [+0,078; +0,182]) | **0,667** (−0,025 [−0,045; −0,008]) |

τ chọn bỏ-một-ngày. Kết luận: U-Net giảm sai số 10–16% ở 1–6 h (với dự báo mới thì khoảng tin cậy còn chứa 0) nhưng **không thắng
công thức nhạt dần không dùng AI** ở mọi dòng; tại 4 tỉnh lân cận không có số đo, không khác dự báo gốc một cách rõ rệt. Vì vậy
trang Mô phỏng chỉ là công cụ thử giả định (what-if), **không** được giới thiệu là giúp dự báo chính xác hơn. Các mẫu cùng đợt /
cùng ngày không độc lập, chỉ có 11–13 ngày trong ba tháng cuối năm. Dữ liệu thô: `runs/nudge_eval/nudge.json` (không commit).

**Mô phỏng trên đợt thời tiết có thật** (10/12, `configs/events.yaml`, `training/build_events.py`) – phần chính của trang Mô phỏng:
"nếu khối không khí lạnh phía Bắc mạnh hơn / yếu hơn / không có thì các tỉnh lạnh khác đi bao nhiêu". Không train lại model.
Tạo dữ liệu (đọc ARCO-ERA5 công khai trên Google Cloud, không cần tài khoản; ERA5 chậm khoảng một tuần nên chỉ có đợt đã qua):
```powershell
..\ai-engine\.venv\Scripts\python -m training.build_events --artifact ../ai-engine/artifacts/weathertwin-unet-1.0.0   # -> ../ai-engine/artifacts/events/<id>/ (~1,8 MB / đợt, không commit)
```
Ba đợt chọn từ `observed_weather_history` 4/10 – 9/12/2026: ba lần nhiệt độ trung bình 15 tỉnh miền Bắc giảm nhanh nhất trong 48 giờ.
(a) Model tái hiện đợt, nhiệt độ trung bình 15 tỉnh miền Bắc sau 48 giờ (°C), "thực tế" là ERA5:

| Bắt đầu (giờ VN) | ERA5 | Dựng từ 34 tỉnh (cách cũ) | Dựng từ bản đồ ERA5 đầy đủ |
|---|---|---|---|
| 01h 8/11 | 14,0 | 20,4 | 18,2 |
| 01h 18/11 | 16,4 | 20,2 | 17,7 |
| 01h 24/11 | 14,4 | 18,7 | 15,0 |

RMSE từng tỉnh ngày 1 / 2 / 3: bản đồ đầy đủ 0,9 / 2,4 / 3,4; dựng từ 34 tỉnh 2,1 / 4,4 / 5,1; khí hậu 3,1 / 4,7 / 4,8 °C. Chỉ có bề mặt,
không có tầng cao thì kém như dựng từ 34 tỉnh.
(b) Đổi độ mạnh khối khí, ảnh hưởng tới nhiệt độ trung bình 15 tỉnh miền Bắc sau 48 giờ (3 đợt theo thứ tự trên): không có khối khí
+4,0 / +4,9 / +4,8 °C; mạnh hơn 50% −1,25 / −2,0 / −1,95 °C. Đối chứng: đổi vùng phía nam 8°N thì miền Bắc thay đổi dưới 0,2 °C.
(c) Số tỉnh rét hại (trung bình ngày < 13 °C), thực tế (Open-Meteo) → mạnh hơn 50%: 9/11 1→1, 10/11 1→2, 19/11 0→1, 20/11 2→4,
25/11 2→5, 26/11 1→4. Bản tái hiện "như thật" của model cho **0 tỉnh** ở cả 6 ngày (thực tế 0–2), tức model hụt rét hại khi tự chạy;
kịch bản lấy số thực tế làm nền rồi cộng phần thay đổi nên không mang theo sai lệch này.
(d) MAE nhiệt độ của bản tái hiện so với Open-Meteo (34 tỉnh × 72 giờ = 2.448 mẫu / đợt): 2,30 / 1,89 / 1,37 °C, sai lệch trung bình
+1,97 / +1,17 / +0,57 °C (gồm cả chênh lệch sẵn giữa ERA5 và Open-Meteo).
Giới hạn: chỉ 3 đợt, một mùa; các mẫu cùng đợt không độc lập; không có số liệu thật để kiểm chứng phần "nếu khác đi"; sau khoảng 60 giờ
kết quả nhiễu; chưa thử với mưa lớn; không phải dự báo và không làm dự báo chính xác hơn.

**Bước 7 – đưa lên server**: tải thư mục artifact về, chép vào `ai-engine/artifacts/weathertwin-1.0.0` trên máy chạy
ai-engine; cài torch (CPU là đủ: một bước mô phỏng chỉ vài chục mili giây).
**Bước 8 – đăng ký** (DRAFT, không tự triển khai), trên máy chạy ai-engine:
```powershell
cd ai-training
..\ai-engine\.venv\Scripts\python -m training.register_model --artifact ../ai-engine/artifacts/weathertwin-1.0.0 --version 1.0.0 --purpose SIMULATION --name WeatherTwin-Net --changelog "<model thắng> ERA5 2010-2021"
```
(`--mongo-uri` hoặc biến `WEATHER_MONGODB_URI` nếu Mongo không ở localhost; purpose chỉ có `SIMULATION`.)
**Bước 9 – triển khai**: trang "Dữ liệu & AI" → "Model AI" (ADMIN) chuyển `TESTING` rồi `DEPLOYED`; simulation-service
gọi `POST /v1/models/reload`, `GET http://localhost:8090/health` thấy id model trong `loadedModels`, trang Mô phỏng hết báo
"chưa có model".

## 5. Dữ liệu cấp tỉnh (đánh giá tại 34 tỉnh)

- `python -m training.data.backfill_openmeteo_archive --start-year 2015 --end-year 2025 [--regions 01,79] [--to-mongo]`:
  Open-Meteo Archive cho 34 tâm tỉnh (Mongo `administrative_boundaries` hoặc `database/mongodb/data/provinces-34.geojson`),
  đúng 20 biến / tên trường / đơn vị như service2 (gió m/s, `pressure` = mực biển, `metricsVersion` 2, kèm `cloudBase`),
  ra `data/openmeteo_archive/<tỉnh>/<năm>.parquet`. Giới hạn lượt có trọng số theo giờ / ngày, thử lại khi
  429/5xx. `--to-mongo` ghi `observed_weather_history` (`meta.sourceCode = OPEN_METEO_ARCHIVE`), xóa đúng khoảng trước
  khi ghi, **không bao giờ ghi 3 ngày gần nhất** (service2 quản lý). Tốn hạn mức Open-Meteo của cả hệ thống: tính trước.
- `python -m training.data.export_mongo --what observations forecast-archive --from 2025-01-01 --out data/export`:
  `observed_weather_history` và `forecast_archive` (dạng dài: `issuedAt`, `validTime`, `leadHours`) ra parquet.
- `training/datasets/stations.py`: gộp parquet, khối giờ đều (T, tỉnh, chỉ số), `ProvinceWindowDataset` (48 h lịch sử
  → 72 h tương lai) cho phân tích theo tỉnh.

## 6. Thêm kiến trúc mới

1. Thêm lớp vào `ai-engine/models_impl/networks/` (cùng giao diện: vào `(B, in_channels, H, W)`, ra phần thay đổi 6 h
   `(B, out_channels, H, W)`, H / W bất kỳ, lớp cuối khởi tạo 0) và khai báo tên trong `NETWORKS`
   (`models_impl/networks/__init__.py`).
2. Tạo `configs/<tên>.yaml` (`model.type: <tên>` + tham số của lớp) và không gian dò trong `training/sweep.py`
   (`SEARCH_SPACES`). Checkpoint / manifest ghi `architecture.entrypoint` nên `UNetEmulator` và server không phải sửa.
3. Thêm cấu hình vào `training.benchmark run --configs …` để thi đấu cùng các model khác.
