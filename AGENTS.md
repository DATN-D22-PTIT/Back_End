# WeatherTwin AI – Bàn giao cho AI agent

> Cập nhật: **2026-12-10 (tối)**. Mọi AI (Claude Code, Codex, Cursor...) **đọc hết file này trước khi làm bất cứ việc gì**. File này là
> nguồn sự thật về: bối cảnh, quy tắc bắt buộc, trạng thái, việc tiếp theo. Chi tiết kỹ thuật từng phần nằm trong các README
> (mục 8). Khi hoàn thành việc lớn, **cập nhật mục 4–6 của file này**.

## 0. Bối cảnh

- Đồ án tốt nghiệp nhóm **DATN-D22-PTIT**: *"Digital Twin – Dự báo & mô phỏng thời tiết bằng AI"* (WeatherTwin AI) cho Việt Nam
  (34 tỉnh / 3.321 xã sau sáp nhập 2025).
- Hai repo, đều làm trên nhánh **`main`** (đã merge hết, không còn nhánh tính năng đang mở):
  - Backend: https://github.com/DATN-D22-PTIT/Back_End → máy chủ dự án: `D:\Ky_Cuoi\Đồ án\Weather_Forecast_Backend`
  - Frontend: https://github.com/DATN-D22-PTIT/Front_End → `D:\Ky_Cuoi\Đồ án\weather_forecast_frontend` (có `AGENTS.md` riêng)
- Tài liệu phạm vi (use case M1–M6, 28 thực thể): `D:\Ky_Cuoi\Đồ án\mo_ta_db_update.md` (ngoài repo).
- Con người: chủ đồ án / người giao việc **Nguyễn Thế Trường** (GitHub `Nguyen-The-Truong`). Đồng đội: `datlt` / `DatLT`
  (GitHub `luongdat2k4`) đóng góp FE (thiết kế trang Dự báo); **Đạt** làm **app mobile** (gọi chung API này).
- Người dùng nói tiếng Việt, thích câu trả lời **ngắn, thẳng**; không thích tính năng không được yêu cầu và giao diện rối.

## 1. Quy tắc bắt buộc (đều từng bị người dùng nhắc / phàn nàn)

1. **Không tự quyết**: không thiết kế lại UI, không thêm tính năng ngoài yêu cầu, không ghi vào DB thật, không refactor lớn
   khi chưa hỏi. Khi rà soát: liệt kê phát hiện → hỏi người dùng → mới sửa. **Tôn trọng UI của đồng đội** (trang Dự báo giữ
   đúng bố cục của datlt).
2. **Git**: chỉ commit / push khi người dùng yêu cầu. **Không** thêm `Co-Authored-By: Claude` hay ghi công AI vào commit / PR.
   Commit message tiếng Anh, ngắn, chia theo nhóm thay đổi. Nhóm push thẳng `main`: luôn `git fetch` + kiểm tra ahead/behind
   trước khi push; trước commit quét để chắc không lộ secret.
3. **Mã lỗi HTTP (quy ước của nhóm, app mobile dựa vào)**: **403 CHỈ khi token hết hạn**; mọi lỗi xác thực / phân quyền khác
   là **401**, phân biệt bằng `code`. 400 (dữ liệu sai) và 5xx giữ nguyên.

   | Trường hợp | HTTP | `code` |
   |---|---|---|
   | Access token hết hạn | 403 | `gateway.token.expired` / `auth.token.expired` |
   | Google ID token hết hạn (đăng nhập mobile) | 403 | `auth.google.idTokenExpired` |
   | Thiếu / sai token | 401 | `gateway.token.missing` / `gateway.token.invalid` / `error.unauthorized` / `auth.google.idTokenInvalid` |
   | Sai vai trò / không phải chủ sở hữu | 401 | `error.forbidden` |
   | Tài khoản bị khóa | 401 | `auth.account.locked` |

   Trong code: `AppException.tokenExpired(...)` là cách **duy nhất** trả 403; còn lại `AppException.unauthorized(...)`
   (commons đã bỏ `forbidden`). `RestAccessDeniedHandler` của mọi service trả 401.
4. **Kiến trúc tầng backend (bắt buộc)**: `controller/` mỏng → `service/` **chỉ interface** (có Javadoc) → `service/impl/XxxServiceImpl`;
   `repository/` (Spring Data `XxxRepository` + `XxxRepositoryCustom/Impl` cho MongoTemplate; MongoTemplate chỉ ở repository/
   và config/); `model/` (`@Document`, **không** gọi là entity); `mapper/` cho **mọi** model→DTO; `client/` cho mọi HTTP ra
   ngoài; `dto/request/*Request`, `dto/response/*Response`; `constant/`; `config/*Properties` (mọi tham số, khai báo ở **cả hai**
   `src/main/resources/application.yml` của module **và** `config-service/src/main/resources/config/<app>/application.yml`);
   `scheduler/`, `component/`, `util/*Utils`, `exception/`. Inject interface, không inject impl. Không dùng cấu trúc theo
   "feature package". Phản hồi bọc `ApiResponse`; lỗi qua `AppException` với khóa i18n có ở **cả** `messages.properties` (vi) và
   `messages_en.properties` (en). Comment / Javadoc tiếng Việt như code hiện có. Dùng service2 làm mẫu.
5. **Frontend**: mọi chữ qua i18next (`src/locales/{vi,en}/translation.json`, giữ hai bản cùng bộ khóa); hằng số trong
   `src/constants/*`; khóa localStorage trong `src/constants/storageKeys.js` (tiền tố `wf_`); gọi API **chỉ** qua
   `src/services/*Api.js` dùng `axiosClient`; **không dùng dữ liệu giả (mock)**; dùng lại component chung trong `src/components`.
6. **Secret** chỉ ở biến môi trường, không commit, không ghi vào `.run/*.run.xml` (được commit) hay yml. Không đưa email của
   người dùng vào code / dịch vụ ngoài.
7. **MongoDB local** (`mongodb://localhost:27017`): chỉ dùng `weather_db`, `weather_auth_db`. Test dùng DB tạm `wf_test_*` rồi
   xóa. **Không đụng** các DB khác trên máy (Fruit, fruit_db, hospicare_db, iot, iot_db, iotdb, shopdunk, xray_app).
   Không tự cấp quyền (ADMIN...) cho tài khoản thật – để người dùng tự làm.
8. **Build**: luôn `mvn clean ...` – extension Java của VS Code ghi file `.class` hỏng vào `target/` (lỗi "Unresolved compilation
   problem", "Code length 0"). Maven trên máy chủ dự án:
   `C:\Users\Admin\.m2\wrapper\dists\apache-maven-3.9.14-bin\1cb7fhup6b5n3bed6kckbrnspv\apache-maven-3.9.14\bin\mvn`
   (không có `mvn` trong PATH của Git Bash). Diagnostics "variable not initialized in the default constructor" / lỗi Lombok của
   IDE là nhiễu, Maven mới là chuẩn.
9. **Mạng**: máy chủ dự án không ra được Open-Meteo qua IPv6 → JVM chạy với `-Djava.net.preferIPv4Stack=true` (đã có trong
   `.run/`). Open-Meteo bản miễn phí 10.000 lượt/ngày, hệ thống dùng ~8.400 → không thêm job gọi Open-Meteo khi chưa tính hạn mức
   (README gốc, mục "Hạn mức Open-Meteo").
10. **Windows**: Python in tiếng Việt ra console cần `PYTHONIOENCODING=utf-8`. Heredoc bash có dấu nháy dễ lỗi → viết script ra
    file rồi chạy.

11. **KHÔNG BỊA (người dùng nhấn mạnh 2/12, đây là đồ án)**: mọi ngưỡng, nhãn phân loại, định nghĩa khoa học trong hệ thống phải
    trích đúng một văn bản / tiêu chuẩn chính thức, ghi trong `docs/tieu-chuan-khi-tuong.md` (nguyên văn + URL + mức kiểm chứng).
    Chưa có nguồn thì **không dùng**: không tự đặt ngưỡng "nóng / lạnh / oi / dễ chịu", không khuyên trang phục / mang ô, không
    gán tên mức cho US AQI như VN_AQI. Chatbot chỉ nêu số liệu và phân loại có nguồn (`MeteoStandards`); LLM bị cấm nhận xét chủ
    quan trong prompt. Không chắc thì nói "chưa xác minh", đừng viết con số từ trí nhớ. Kết quả đo (độ chính xác...) phải nêu rõ
    đo trên bộ nào, bao nhiêu mẫu, ai gán nhãn.

## 2. Kiến trúc

Spring Boot 3.2.4 / Spring Cloud (Java 17, chạy được trên JDK 22), MongoDB 8, Hazelcast, React 18 + Vite 5 + PrimeReact (FE),
Python 3.10 FastAPI (ai-engine).

| Thành phần | Cổng | Vai trò |
|---|---|---|
| `service-registry` | 8761 | Eureka |
| `config-service` | 8888 | Cấu hình tập trung (native) – sửa yml ở đây thì build + chạy lại config-service |
| `api-gateway` | 8080 | Cổng duy nhất `/api/v1/**`, kiểm tra JWT, CORS |
| `hazelcast-service` | 8083 / 5701 | Cache phân tán |
| `authen-service` | 8084 | Đăng ký / đăng nhập (mật khẩu, OTP, Google / Microsoft SSO web, **Google cho mobile**), refresh token, quản trị người dùng, nhật ký (`weather_auth_db`) |
| `service1` | 8081 | Bản đồ & địa lý (M1), thông báo, tùy chọn cá nhân, cảnh báo, không khí, biển, bão, lũ |
| `service2` | 8082 | Dự báo theo vị trí (M2), quan trắc, lưu `forecast_archive` cho huấn luyện |
| `simulation-service` | 8085 | Mô phỏng what-if (M3) + Dữ liệu & AI (M5), xuất Excel |
| `ai-engine` | 8090 | Python FastAPI: nạp model đã triển khai, chỉ `/v1/simulate` (không có dự báo bằng AI). Kiến trúc mạng + lõi emulator dùng chung với ai-training ở `models_impl/` (`networks/`, `emulator_core.py`) |
| `ai-training` | – | Folder riêng cho huấn luyện: **định nghĩa bài toán + thuật toán** (README mục 1), pipeline ERA5, notebook Colab / Kaggle, đánh giá, export, đăng ký model. Tự thêm `../ai-engine` vào `sys.path` |
| Frontend (Vite) | 5174 | Nhóm chạy `npm run dev -- --port 5174` |

Module dùng chung: `commons` (ApiResponse, AppException, i18n), `security-common` (JWT). Mọi service tự kiểm tra JWT
(`security-common`), không tin header `X-User-*`. Đường dẫn `/internal/**` (đồng bộ nguồn dữ liệu) gateway không định tuyến.

## 3. Chạy hệ thống

1. MongoDB 8 chạy ở `localhost:27017`. Lần đầu / sau khi kéo code mới: chạy script khởi tạo (idempotent, không xóa dữ liệu):
   `mongosh "mongodb://localhost:27017" --file database/mongodb/01_init_weather_auth_db.js`, `02_init_weather_db.js`,
   `03_seed_weather_db.js` (xem `database/mongodb/README.md`).
2. Build: `mvn clean install` (hoặc `-DskipTests`).
3. Khởi động **theo thứ tự**, chờ từng service lên: registry → config → hazelcast → authen → service2 → service1 →
   simulation → gateway, rồi ai-engine (không bắt buộc). IntelliJ: các cấu hình trong `.run/`. Dòng lệnh:
   `java -Djava.net.preferIPv4Stack=true -jar <module>/target/<module>-1.0.0.jar`.
4. ai-engine: `cd ai-engine && .venv/Scripts/python -m app` (lần đầu tạo venv: xem `ai-engine/README.md` mục 2).
5. Frontend: trong repo FE `npm install` rồi `npm run dev -- --port 5174`, mở http://localhost:5174 (dùng `localhost`, không dùng
   `127.0.0.1`). Vite chạy nền bởi agent thường tự tắt sau ~2 giờ.
6. Biến môi trường quan trọng (đầy đủ: README gốc mục "Cấu hình & biến môi trường", `.env.example`): `JWT_SECRET` (**bắt buộc**
   từ 9/12: khóa mặc định trong yml là công khai, service không khởi động với nó – `JwtSecretGuard` / gateway – trừ khi
   `JWT_ALLOW_DEFAULT_SECRET=true`, chỉ máy dev; `.run/` và test Maven đã bật sẵn. Trên máy chủ dự án đã đặt giá trị ngẫu nhiên
   bằng biến người dùng – đổi thì mọi token cũ hết hiệu lực), `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `FRONTEND_URL` (**phải đúng cổng FE**, vd. `http://localhost:5174`),
   `GOOGLE_ALLOWED_AUDIENCES` (tùy chọn, app iOS), `AI_ENGINE_URL`. Trên máy chủ dự án 3 biến Google / FRONTEND_URL đã đặt bằng
   `setx` (registry `HKCU\Environment`) – IntelliJ / terminal mở trước đó phải mở lại mới thấy.
7. Kiểm tra nhanh: `GET http://localhost:8080/api/v1/forecast/hourly?locationId=01&hours=1` → 200;
   `GET /api/v1/auth/providers` → Google `enabled: true`.

## 4. Trạng thái chức năng (2026-10-27)

| Module | Trạng thái | Ghi chú |
|---|---|---|
| M1 Bản đồ | ✅ | 12 lớp, heatmap lưới, timeline 24h, cảnh báo KTTV, không khí, biển, bão (GDACS), lũ (GloFAS), địa điểm yêu thích |
| M2 Dự báo | ✅ | Giờ / 7–10 ngày / đối chiếu hôm qua. FE: giao diện **của datlt**, dữ liệu thật, bấm thẻ giờ / dòng ngày / nút AQI để xem chi tiết. Không dùng AI (đã bỏ thẻ "Đánh giá từ AI Twin") |
| M3 Mô phỏng | ✅ (8/12: "Nền" đổi thành "Dự báo gốc"; bảng "So sánh với thực tế" có thêm MAE / RMSE / sai lệch của dự báo gốc – chỉ giờ có nguồn FORECAST / FORECAST_ARCHIVE – để so với mô phỏng; "thực tế" là Open-Meteo Archive, không phải số đo trạm. Ý tưởng "chỉnh theo thực đo trạm rồi mô phỏng" chưa làm được vì không có dữ liệu trạm – để hướng phát triển. 8/12 tối: kịch bản có `mode` SHOCK (áp một lần, mặc định) / SUSTAINED (duy trì suốt H giờ, ai-engine kéo bản kịch bản về đối chứng + điều chỉnh sau mỗi bước 6 h); phiên gửi engine và lưu kết quả cho **đủ 34 tỉnh** (chỉ tỉnh của kịch bản bị điều chỉnh, đánh giá chỉ tính tỉnh của kịch bản)) | Kịch bản (tỉnh / vùng khí hậu / vùng vẽ), phiên, bản đồ kết quả, so sánh thực đo, xuất Excel. **Nút Chạy trả 409 `simulation.model.unavailable` cho tới khi có model SIMULATION được DEPLOYED** (người dùng quyết định: không có model giả) |
| M3 – đợt thời tiết có thật (10/12, **phần chính của đề tài**) | ✅ | Thẻ đầu trang Mô phỏng: chọn 1 trong 3 đợt không khí lạnh tháng 11/2026, chọn độ mạnh khối khí phía Bắc (không có / yếu hơn 50% / như thật / mạnh hơn 50%) → bản đồ, so với thực tế, số tỉnh rét hại theo ngày. API `/simulation/events`, `/events/{id}/runs`, `/sessions/{id}/severe-cold`. Số đo, giới hạn: ai-training README mục 4 "Mô phỏng trên đợt thời tiết có thật" |
| M4 Chatbot | ✅ đã thử đầu-cuối 10/12 (hỏi → xác nhận → chạy U-Net → hỏi tiếp kết quả); chưa biết "đợt thời tiết có thật" | `chatbot-service` (8086) + khung chat FE; lịch sử giữ 7 ngày; API cho mobile ở `chatbot-service/README.md` |
| M5 Dữ liệu & AI | ✅ | Dữ liệu đầu vào, tra cứu thực đo, xuất Excel, phiên bản model (đăng ký / triển khai / gỡ), nguồn dữ liệu (bật / tắt, đồng bộ ngay) |
| M6 Tài khoản | ✅ | Hồ sơ, đổi mật khẩu, vai trò (admin), tùy chọn lưu theo tài khoản, thông báo, lịch sử hoạt động (của mình + toàn hệ thống cho admin) |
| SSO Google | ✅ | Web: chuyển hướng OAuth2. Mobile: `POST /api/v1/auth/oauth2/google/token {idToken}` (authen-service/README.md) |

Kiểm thử (10/12): backend **429 test** (gateway 13, authen 35, hazelcast 10, service1 181, service2 108, simulation 30, chatbot 52, trong đó 3 test đo / xuất dữ liệu cần bật riêng), pytest
ai-engine 38 + ai-training 29 (chạy `..\ai-engine\.venv\Scripts\python -m pytest` trong `ai-training/`), FE build OK (FE không
có unit test). Chatbot đã push 2/12 (agent, chuẩn khí tượng có nguồn, tách `ChatServiceImpl` thành `RuleBasedResponder` / `SimulationActionRunner` / `PlatformData`).

Dữ liệu trên máy chủ dự án: 1 tài khoản (đã có ADMIN từ 27/11); `ai_model_versions` (8/12): **U-Net 1.0.0 DEPLOYED** (từ 8/12, người dùng yêu cầu; ConvLSTM 1.0.0 → RETIRED), U-Net + attention (seed3), Swin U-Net ở DRAFT; artifact ở `ai-engine/artifacts/weathertwin-*-1.0.0` (không commit), cả 4 đã thử nạp + mô phỏng được. Cả 4 dùng cùng kho ERA5 (bắt đầu 2018 → train thực tế 2018–2021, val 2022, test 2023–2024). **Benchmark đủ 4 model (8/12)**: `ai-engine/artifacts/benchmark_all/report/results.md` (+ `results.json`, hình) – tỉ số RMSE / persistence (val, 24–72 h, lãnh thổ VN): **U-Net 0.542 ± 0.005 (3 seed, thắng)**, Swin U-Net 0.569 ± 0.008 (3 seed), U-Net attention 0.570 ± 0.007 (3 seed), ConvLSTM 0.617 ± 0.002 (2 seed). Cập nhật 15/12: thêm seed 1, 2 cho U-Net / Swin (báo cáo 1 seed cũ ở `report_1seed_20261208/`); U-Net / Swin không qua sweep → ghi rõ trong báo cáo. Bản DEPLOYED vẫn là U-Net seed 42 (0.545): hiệu chỉnh và mô phỏng đợt có thật đều đo trên bản này, không đổi sang seed 2. Đã chuyển DEPLOYED sang U-Net (`weathertwin-unet-1.0.0`) theo yêu cầu người dùng 8/12; 7 vùng khí hậu;
`observed_weather_history` 3/10 → 23/10 (service2 tự nạp bù tối đa 30 ngày khi chạy lại); `forecast_archive` 234 bản; ngưỡng
lũ mới có ở 9/23 trạm (job tính 1 trạm / 4 giờ, chỉ khi service1 đang chạy).

## 5. Việc tiếp theo

**A. Người dùng tự làm (agent không làm thay):**
1. (Đã xong – tài khoản của người dùng có ADMIN.) Tài khoản mới cần ADMIN thì:
   `mongosh "mongodb://localhost:27017/weather_auth_db" --eval 'db.users.updateOne({ email: "<email>", "roles.role": { $ne: "ADMIN" } }, { $push: { roles: { role: "ADMIN", assignedAt: new Date(), assignedBy: null } } })'`
2. Đăng ký tài khoản **Copernicus CDS** (tải ERA5) và tạo `~/.cdsapirc`. Lần đầu (11/11) bị CDS chặn "nghi là bot" → thử
   lại hôm sau bằng Gmail thật, tên không dấu. Dự phòng không cần tài khoản: `training.data.download_arco` (ARCO-ERA5 trên
   Google Cloud, cùng dữ liệu, cùng định dạng ra; notebook đặt `SOURCE = "arco"`; tầng cao nặng ~60 GB đọc / tháng).
3. Thêm Gmail của nhóm / giảng viên vào **Test users** (Google Auth Platform → Audience) hoặc Publish app.
4. **Đổi Google client secret trước khi công khai app** (secret từng lộ trong chat): Clients → *Add secret* → đặt lại
   `GOOGLE_CLIENT_SECRET` → tắt secret cũ.
5. Quyết định xóa hay giữ `src/mocks/weatherData.js` bên FE (không còn chỗ nào dùng).
6. Thông báo đẩy: tạo dự án Firebase, tải khóa service account (lưu ngoài repo), `setx FIREBASE_CREDENTIALS_FILE <đường dẫn>`,
   khởi động lại service1; chạy lại `02_init_weather_db.js` để có validator `user_devices` (README gốc mục "App mobile").

**B. Huấn luyện và ghép model AI (việc chính tiếp theo)** – mọi thứ ở `ai-training/README.md` (mục 1: bài toán mô phỏng /
dự báo, luồng mô phỏng, thuật toán, đánh giá; mục 4: các bước; notebook `ai-training/notebooks/train_colab.ipynb`):
1. **Chờ người dùng quyết các điểm mở** ở `ai-training/README.md` mục 1.6 (bản đồ ban đầu từ GFS; trả / hiển thị bản đồ
   lưới thay đổi trên trang Mô phỏng; ensemble) – không tự làm. Đã làm 8/12: kịch bản "duy trì suốt H giờ" (`mode`) và
   kết quả đủ 34 tỉnh.
2. Code đã sẵn (2026-11-11), người dùng chạy trên Colab theo notebook (`ai-training/notebooks/train_colab.ipynb`, README mục
   1.7 + 4): tải ERA5 vùng 0–35°N, 90–130°E + 850/500 hPa → tiền xử lý → `training.sweep` (Optuna, mỗi model) →
   `training.benchmark run` (U-Net, U-Net + attention, Swin U-Net, ConvLSTM × 3 seed (ConvLSTM 2) + `unet_narrow` thí nghiệm
   vùng) → `training.benchmark report` (bảng, hình, model thắng = `winnerRun`). GPU máy chủ dự án chỉ RTX 3050 4 GB.
3. `training.export --run <winnerRun>` → thư mục artifact (`model.json`, `model.pt`, `stats.json`…) → chép vào
   `ai-engine/artifacts/` → `training.register_model` (tạo bản DRAFT trong `ai_model_versions`).
4. Trang **Dữ liệu & AI → Model AI** (ADMIN): chuyển TESTING → DEPLOYED (purpose `SIMULATION`) → ai-engine tự nạp → nút Chạy mô
   phỏng hoạt động. Hợp đồng `/v1/simulate`: `ai-engine/README.md` mục 3, `simulation-service/README.md`.
5. **Hiệu chỉnh tham số đồng hóa / vùng điều chỉnh (8/12, ĐÃ ÁP)**: trước đây tự đặt (OI 250 km / 0,1; vùng 50 / 150 /
   30 km). Nay ước lượng bằng `training.calibrate_analysis` trên ERA5 (Hollingsworth–Lönnberg trên train → kiểm chứng chéo
   bỏ-một-tỉnh trên val → Desroziers; README ai-training bước 6b) – **không train lại, benchmark không đổi**. Kết quả (chạy
   Colab 8/12, file ở `ai-engine/artifacts/calibration_in/calibration/`, không commit): L / noise theo biến t2m, d2m 200 km
   / 0,1; u10, v10 125 / 0,2; msl 400 / 0,003; tp 100 / 0,3; tcc 150 / 0,2; RMSE dựng lại tỉnh trên test giảm 1–12 % so
   với tham số cũ. Vùng điều chỉnh: lõi √(diện tích tỉnh / π) (simulation-service gửi `areaKm2`), tắt dần theo L đã chọn
   (người dùng đồng ý không dùng L của H-L 665 km: Gauss khớp sai, biến kịch bản 1 tỉnh thành cả vùng, hiệu ứng 48 h gấp
   ~2), trộn 27,8 km. Đã ghi vào `model.json` của 4 artifact (bản cũ `model.json.bak-20261208`) và `configs/era5_vn.yaml`.
   Kiểm chứng `training.simulation_checks` (U-Net, Hà Nội +2 °C, chỉ Hà Nội thuộc kịch bản): không điều chỉnh = baseline
   tuyệt đối; +2 / +1 ≈ 2; hiệu ứng tại Hà Nội sau hiệu chỉnh ~+1,0 °C (6 h), +0,45 (24 h), +0,31 (48 h), +0,14 (72 h).
   Báo cáo: `ai-training/runs/simulation_checks_{before,after}/` (không commit). Cần khởi động lại ai-engine để nạp.
   **9/12**: engine chỉ trải điều chỉnh từ tỉnh có tham số khác 0 (trước đó, khi simulation-service gửi đủ 34 tỉnh, tỉnh không
   điều chỉnh "chặn" vùng điều chỉnh – khác lúc hiệu chỉnh). `training.simulation_checks --mode SHOCK|SUSTAINED` (U-Net, Hà Nội
   +2 °C, baseline 2026-12-07 18:00 UTC, một lần chạy): SHOCK +1,04 / +0,45 / +0,31 / +0,14 °C ở 6 / 24 / 48 / 72 h (khớp số sau
   hiệu chỉnh); SUSTAINED +2,00 mọi hạn, 4 tỉnh lân cận 42–82 km +1,88…+1,99; không điều chỉnh = baseline. Báo cáo:
   `ai-training/runs/simulation_checks_unet_{shock,sustained}/` (không commit), số liệu ghi ở ai-training README bước 6b.
   **10/12**: `SUSTAINED` chỉ giữ chỉ số được điều chỉnh (`_sustain` / `_SUSTAINED_VARIABLES` trong `unet_emulator.py`), chỉ số khác
   do model tính – trước đó mọi biến bề mặt bị giữ nên độ ẩm, mây, gió... ở vùng kịch bản luôn trùng dự báo gốc (phiên chạy trước
   10/12 vẫn là số cũ, muốn số mới thì chạy lại). FE trang kết quả: mở sẵn chỉ số đã chỉnh + chế độ chênh lệch, tỉnh kịch bản và
   tỉnh đổi nhiều lên đầu, ghi "Không đổi", thang màu theo chênh lệch thật.
   **10/12 – đã đo "nhập số đo hiện tại để U-Net tính lại"** (`training.nudge_eval`, bảng ở ai-training README bước 6b): không thắng
   công thức độ lệch nhạt dần không dùng AI → không làm tính năng này; trang Mô phỏng giữ như hiện tại, chỉ gọi là công cụ thử giả
   định, không nói là giúp dự báo chính xác hơn.
   **10/12 – mô phỏng trên đợt thời tiết có thật**: dữ liệu đợt ở `ai-engine/artifacts/events/` (không commit; máy khác chạy
   `python -m training.build_events --artifact <thư mục artifact U-Net>`). Thêm đợt mới: thêm vào `ai-training/configs/events.yaml` rồi chạy lại (ERA5 chậm ~1 tuần); FE cần
   tên loại ở `simulation.event.types` nếu không phải `COLD_SURGE`.
6. Sau đó (khi được yêu cầu): ablation trên model thắng (bỏ t−6 h, bỏ tầng cao, bỏ giai đoạn 2). Dữ liệu lịch sử dài cho
   tỉnh (đánh giá): `training.data.backfill_openmeteo_archive` (tốn hạn mức Open-Meteo – hỏi trước).

**C. App mobile (Đạt)**: dùng chung REST API qua gateway. Đăng nhập Google: lấy Google ID token (Android `serverClientId` = Web
client ID) → `POST /api/v1/auth/oauth2/google/token`. Cần OAuth client Android (package + SHA-1) / iOS (bundle ID) trên Google
Cloud; app iOS → đặt `GOOGLE_ALLOWED_AUDIENCES=<web>,<ios>`. Bắt **403 = hết hạn** (làm mới token / lấy ID token mới), 401 xem
`code`. Nếu Đạt mở PR, review theo mục 1. Lịch sử cho app: tra cứu `GET/POST/DELETE /api/v1/locations/recent`, hoạt động
`GET /api/v1/auth/me/audit-logs`, thông báo `GET /api/v1/notifications`, **thời tiết đã qua** (thêm 11/11, công khai)
`GET /api/v1/forecast/history/hourly|daily?locationId&from&to` – cùng định dạng `/forecast/hourly|daily` (service2 README 13.5).
**Thông báo đẩy FCM (thêm 11/11)**: app đăng ký `POST /api/v1/notifications/devices {token, platform, locale}`, bỏ
`DELETE /devices/{token}` trước khi đăng xuất; service1 đẩy mọi thông báo mới + broadcast (`PushNotificationService`,
`FcmClient` HTTP v1, ký JWT bằng jjwt, không dùng SDK Firebase), collection `user_devices`. Tổng hợp mọi endpoint cho app +
các bước Firebase: README gốc mục **"App mobile"**. Chưa gửi được tới khi người dùng đặt `FIREBASE_CREDENTIALS_FILE` (mục 5A).

**D. Tồn đọng kỹ thuật (chỉ làm khi được yêu cầu):**
- Code trùng giữa service1 / service2 (JobLockManager, BulkWriteSupport, GeoCache, HazelcastClientConfig, MongoConfig,
  AdministrativeBoundary, UserPreference, utils) – người dùng quyết định **chưa** gom vào commons.
- Hai chức năng tìm kiếm / định vị song song (service1 `/geo`, service2 `/locations`).
- Ngưỡng lũ còn thiếu 14/23 trạm (có thể đề xuất tăng tốc job – hỏi trước vì tốn hạn mức).
- (Đã làm 10/12) Open-Meteo mất kết nối: job tỉnh / lưới của service1 chạy lại trong cùng lượt (`app.weather.job-retries` 2,
  `job-retry-delay` 3m); trang Dự báo tự tải lại mỗi 30 giây, tối đa 5 lần (`FORECAST_RETRY`).
- GDACS (bão) đôi khi timeout do máy chủ gdacs.org – job tự thử lại mỗi 30 phút.

**E. Người dùng đã hoãn – KHÔNG tự khởi động:** hướng Digital Twin (đồng bộ, hiệu chỉnh độ trung thực, what-if từ trạng thái
sống, phát lại); nguồn dự báo cảnh báo dạng cắm được (OPEN_METEO | AI_MODEL); radar RainViewer mượt hơn; refactor
gom code trùng.

**F. M4 Chatbot (agent)**

**Cấu trúc code chatbot (2/12)**: `ChatServiceImpl` chỉ quản lý hội thoại và điều phối; `ChatAgent` (agent) → nếu không dùng được thì `RuleBasedResponder` (luật + Ollama + câu mẫu); `SimulationActionRunner` chạy mô phỏng sau khi người dùng xác nhận; `PlatformData` là phần lấy dữ liệu dùng chung của hai luồng; `util/ValueUtils` đọc số liệu. Đo chất lượng cho báo cáo: **không dùng** `agent-cases.tsv` / `agent-holdout.tsv` (do AI viết, chỉ để chỉnh prompt); dùng bộ câu thật điền theo `agent-real-template.tsv` (người viết không xem prompt, hai người gán nhãn độc lập, khóa trước khi đo, đo một lần), báo cáo có khoảng tin cậy Wilson. Các mục service1 trong `docs/tieu-chuan-khi-tuong.md` đã sửa theo nguồn (8/12, mục 5 của file đó): AQI theo tên mức của US EPA, cảnh báo theo QĐ 18/2021 (nắng nóng > 35 °C, rét hại TB ngày < 13 °C, mưa to / rất to), gió theo cấp Beaufort (Met Office), sương mù theo WMO (< 1 km), sóng theo WMO 3700, bão / ATNĐ theo cấp gió; bỏ các mục không có nguồn (oi bức, dông, sương giá, kết luận "giờ đi làm"). `thunderRisk` đã bỏ (9/12, không có văn bản; xem mục 6).

**Fine-tune agent dự phòng (3–8/12)**: `ai-training/chatbot/` (README ở đó: bước làm + bảng kết quả). Qwen2.5-3B-Instruct QLoRA
trên Colab → GGUF → Ollama model `weathertwin-agent` (đã tạo trên máy chủ dự án; file GGUF không commit). Đã nối vào chatbot:
Groq agent → **`LocalAgent`** (model fine-tune chỉ chọn công cụ + tham số hoặc một câu mẫu `REPLY_KEYS`; văn bản tự do và địa danh
không có trong hội thoại bị bỏ; số liệu / câu trả lời do luồng luật) → từ khóa + Ollama. Đo (`AgentEvalTest -Dchatbot.eval=local-agent`)
trên 200 câu test: fine-tune 180/200 (90%), Qwen gốc 110/200 (55%), Groq 157/183 (86%, còn 17 câu chưa đo). Phát hiện: bộ 2.000 câu
thiếu câu bot trả lời trong ngữ cảnh câu hỏi tiếp → đã bổ sung câu trả lời **thật** của hệ thống (`ContextReplyExportTest`,
`context_replies.tsv`) vào dữ liệu và bộ đo `agent-synthetic-followup-ctx.tsv` (fine-tune 13/18, Groq 13/18, Qwen gốc 1/18).
**Bản 2 đã train (9/12)** trên `data/` mới (có câu bot + 97 câu `sustained`) và đang dùng (Ollama `weathertwin-agent`; bản 1 =
`weathertwin-agent-v1`): 200 câu 181/200, hỏi tiếp có câu bot 16/18 (bản 1 13/18), `sustained` 14/16 (bảng ở ai-training/chatbot
README). **9/12: người dùng chọn dùng model của mình thay Groq** –
trên máy chủ dự án đặt biến người dùng `LLM_ENABLED=false` (chatbot không gọi Groq; chọn công cụ bằng `LocalAgent`, câu trả lời
do luồng luật). Bật lại Groq: xóa biến đó rồi khởi động lại chatbot-service. Luồng luật / `LocalAgent` cũng đặt `mode` SUSTAINED
cho thẻ mô phỏng (luật: câu có "duy trì / liên tục / suốt / giữ nguyên"; `LocalAgent`: tham số `sustained`). Đo lại bản 1 (9/12):
200 câu 179/200, bộ `sustained` 15/16; sau khi chấm `hours` bỏ trống = 24 giờ mặc định là đúng: 183/200 (ai-training/chatbot
README). Ngữ cảnh hội thoại nhớ cả chế độ duy trì (`lastSustained`) khi bot hỏi lại thông tin còn thiếu; câu tóm tắt thẻ có
dòng "Cách áp"; "suốt" đứng một mình (vd. "trong suốt 48 giờ") không còn bật SUSTAINED. Luồng luật đã có `UnsupportedTerms` (`app.chat.unsupported-terms`): hỏi khái niệm chưa có tiêu chuẩn (nồm,
oi, dễ chịu...) thì nói rõ không kết luận, chỉ nêu số liệu.

**Hiện trạng (30/11) – đã hết đóng băng, người dùng phụ trách `chatbot-service`:**
- Hiểu câu hỏi: từ khóa trước, câu không có từ khóa thì hỏi Qwen2.5-3B (Ollama, JSON theo schema); số liệu / thông số do code
  tách; địa danh lấy từ `administrative_boundaries` (kể cả tỉnh cũ) hoặc service2; thiếu thông tin thì hỏi lại; nhớ ngữ cảnh
  trong hội thoại. **Chưa fine-tune** – chỉ làm nếu điểm đo không đủ.
- Đo: `src/test/resources/understanding-cases.tsv` (dev / holdout, **không chỉnh theo holdout**), chạy
  `mvn clean test -pl chatbot-service -am` thêm `-DargLine="-Dchatbot.eval=ollama"` để đo cùng model. 30/11: dev 47/47,
  holdout 42/45 (chỉ luật: 94% / 73%). Nên bổ sung câu thật của người dùng.
- Lịch sử chat giữ **7 ngày** (người dùng chốt; `app.chat.retention` + TTL). API cho web / mobile: `chatbot-service/README.md`.
- **Chatbot dạng agent (2/12) – ĐỪNG quay lại kiểu if/else theo từng câu hỏi** (người dùng đã phản đối cách vá từng trường hợp):
  `ChatAgent` cho Groq `openai/gpt-oss-120b` tự chọn công cụ (`AgentTools`: thời tiết, so với hôm qua, không khí, cảnh báo / bão /
  lũ, đề xuất mô phỏng, đọc kết quả mô phỏng), `AgentToolExecutor` chạy bằng token người dùng, `qwen/qwen3.8-27b` viết câu trả lời.
  **Luật hành vi nằm trong `prompts/agent-system.md`** (sửa chữ, không sửa code; `CHAT_AGENT_PROMPT_FILE` để sửa không cần build).
  Code chỉ giữ phần không được sai: `AnswerWriter.supported` loại câu có số không đến từ công cụ, `SimulationProposer` kiểm quyền /
  khoảng giá trị / giới hạn giờ, mô phỏng chỉ tạo thẻ chờ bấm xác nhận. Lỗi / hết hạn mức / thiếu khóa → lùi về luồng luật cũ
  (`QueryUnderstanding` + Ollama + câu mẫu). Khóa chỉ ở biến môi trường `GROQ_API_KEY` / `LLM_API_KEY`. Gói miễn phí Groq: 1.000
  lượt/ngày, 8.000 token/phút (~3 câu/phút) và **200.000 token/ngày cho `openai/gpt-oss-120b`** (cửa sổ trượt 24 giờ; thông báo
  429 của Groq ngày 3/12: "tokens per day (TPD): Limit 200000"). Mỗi lượt agent ~1.500 token → cả hệ thống chỉ ~130 lượt agent/ngày
  (chat + đo dùng chung); hết thì chatbot lùi về luồng luật. Bộ đo chạy tiếp được qua nhiều ngày (`eval-results/*.progress.tsv`). Đo: `agent-cases.tsv` (dev) và `agent-holdout.tsv` (chưa dùng để chỉnh), xem README
  chatbot. Lần đo đầu 2/12: dev 64/70 (91%), holdout 17/19; sau đó sửa prompt chung và lỗi `null` ở tham số tùy chọn (Groq từ chối
  lệnh gọi nếu schema không cho phép null). Còn lại: chưa chạy thử xác nhận mô phỏng qua chat với model mới; nên bổ sung câu hỏi
  thật vào bộ holdout.

Phương án ban đầu (11/11):

Người dùng yêu cầu làm **toàn bộ**, chỉ bắt đầu code khi model
mô phỏng đã train xong và DEPLOYED (mục B). Phương án đã chốt:
- **Phương án C, không dùng API trả phí**: Qwen2.5-3B-Instruct fine-tune QLoRA trên Colab (T4 miễn phí) → xuất GGUF Q4 (~2 GB)
  → chạy bằng **Ollama** trên máy chủ dự án (RTX 3050 4 GB; 7B không vừa VRAM). Ollama + `qwen2.5:3b` đã cài (11/2026).
- **Phạm vi**: (1) hỏi thời tiết / dự báo / cảnh báo / AQI / bão / lũ – agent lấy **số liệu thật từ API của bản đồ và dự báo**
  (service1, service2); (2) mô phỏng: hiểu câu nói → thông số kịch bản (kiểm tra theo `/simulation/params`, `/limits`) → tạo
  kịch bản + chạy (`/scenarios`, `/runs`) → chờ phiên xong → lấy `/results` → trả kết quả cho người dùng; (3) giải thích kết quả
  phiên mô phỏng; (4) lưu lịch sử hội thoại theo tài khoản.
- **Nguyên tắc chống bịa số**: LLM chỉ (a) chuyển câu nói thành tool call JSON và (b) diễn đạt lại; mọi số liệu / so sánh
  baseline vs mô phỏng do code tính. Gọi các service bằng **token của người dùng** (giữ phân quyền: mô phỏng chỉ RESEARCHER /
  ADMIN).
- **Kiến trúc dự kiến**: `chatbot-service` (Java, cổng 8086, đúng cấu trúc tầng mục 1.4, gọi Ollama qua `client/`), gateway
  `/api/v1/chat/**`, lịch sử chat trong `weather_db`; phần huấn luyện ở `ai-training/chatbot/` (sinh tự động vài nghìn câu
  tiếng Việt kèm tool call đúng từ 34 tỉnh / 7 vùng / tham số / cách nói; ~100 câu viết tay làm tập test).
- **Thực nghiệm cho báo cáo**: Qwen 3B gốc vs 3B fine-tune (có thể thêm 1.5B): đúng tool, đúng thông số, không sai số liệu,
  thời gian phản hồi.
- Đã làm: thẻ thông số phải bấm xác nhận trước khi chạy mô phỏng; khung chat là nút nổi trên mọi trang.

## 6. Quyết định đã chốt (đừng đổi lại)

- **Cảnh báo / phân loại của service1 + FE chỉ theo nguồn** (8/12, `docs/tieu-chuan-khi-tuong.md` mục 4–5). Thay đổi API cho app
  mobile: bỏ `verdict` của khung giờ đi làm (chỉ còn xác suất / lượng mưa + câu trung tính), loại cảnh báo còn HEAT,
  COLD_SEVERE, HEAVY_RAIN, STRONG_WIND, FOG, ROUGH_SEA, STORM, FLOOD; cấp bão còn LOW / TROPICAL_DEPRESSION / STORM (tính lúc
  trả, không lưu trong `tropical_cyclones`).
- **9/12 (thay đổi API cho app mobile)**: bỏ `thunderRisk` ở `/forecast/hourly|daily` (+ history) – không có tiêu chuẩn chính thức
  cho ngưỡng CAPE / LI, chỉ còn số `cape` / `liftedIndex` / `convectiveInhibition`, dông theo mã WMO 95/96/99; lớp bản đồ
  `thunder` đổi tên "CAPE". Cảnh báo sóng `ROUGH_SEA` / `warning` của `/map/marine`: WARNING khi sóng **từ 2 m** ("sóng lớn",
  QĐ 18/2021 Điều 5 khoản 13), DANGER trên 4 m (WMO mã 6+). Nội dung thông báo cảnh báo chỉ còn loại / nơi / thời gian (bỏ câu
  khuyên). Tab "Đối chiếu hôm qua" của FE chỉ nêu chênh lệch số, bỏ ngưỡng tự đặt và câu khuyên. Chatbot: thẻ xác nhận mô
  phỏng có `mode` (SHOCK / SUSTAINED), hỏi kết quả phiên được cho mọi tỉnh. DB thật đã dọn: `category` của bão, `metrics.thunderRisk`,
  collection rỗng `weather_db.legacy_boundaries` / `audit_logs`.
- Trang Dự báo dùng **giao diện của datlt**, chỉ thêm chi tiết khi bấm (9/12, người dùng yêu cầu: thanh thẻ nền kính dễ đọc,
  biểu đồ diễn biến 9 chỉ số tương tác được – gió có mũi tên hướng từng giờ + gió giật, nhiệt độ có cảm giác như –, thẻ Mặt
  trời & Mặt trăng có giờ trăng mọc / lặn (bỏ "giờ vàng": chưa có nguồn), thẻ Biển & sóng, Nông nghiệp; lưới ô "Chi tiết" đã
  thử rồi bỏ theo ý người dùng); tooltip tỉnh / xã trang Bản đồ kèm chỉ số đi kèm (`extra` của `/map/weather`); trang Mô phỏng (3 thẻ từ 10/12) và Dữ liệu & AI (5 thẻ) giữ giao
  diện hiện tại.
- **Mô phỏng trên đợt thời tiết có thật là hướng chính của đề tài (10/12, người dùng duyệt)**: kịch bản = đổi độ mạnh khối không khí lạnh
  của một đợt đã xảy ra, nền = diễn biến thực tế; chế độ tự đặt thông số (+2 °C một tỉnh) giữ làm phần phụ. Luôn nói rõ: giả định của
  model, không phải dự báo; chỉ 3 đợt; model tự chạy thì hụt rét hại (0 tỉnh so với thực tế 0–2).
- Không có model giả / baseline: chưa có model thì không chạy mô phỏng.
- **Phân vai (2026-11-05)**: trang chủ (Bản đồ) + trang Dự báo = dự báo thời tiết chính từ Open-Meteo, **không dùng AI**;
  model AI **chỉ** cho trang Mô phỏng (digital twin what-if). Đã gỡ `/v1/forecast`, purpose model chỉ còn `SIMULATION`
  (bỏ FORECAST / NOWCAST ở ai-engine, ai-training, simulation-service, FE, validator Mongo), đã bỏ thẻ "Đánh giá từ AI Twin".
  Không thêm lại dự báo bằng AI / model hiệu chỉnh sai số.
- **Chọn model AI bằng thực nghiệm (2026-11-11)**: 4 kiến trúc thi đấu cùng luật (cùng dữ liệu, cùng ngân sách dò thông số,
  chọn trên val, test dùng một lần, nhiều seed); không chọn trước model chính. ConvLSTM giữ lại nhưng train "nhẹ".
  Vùng tính toán 0–35°N, 90–130°E + tầng 850/500 hPa, **chấm điểm / hiển thị chỉ trong lãnh thổ Việt Nam**; tính cần thiết
  của vùng đệm chứng minh bằng thí nghiệm `unet_narrow`.
- **Chatbot (2026-11-11)**: LLM tự chạy (Qwen2.5-3B + QLoRA + Ollama), **không dùng API trả phí**; LLM không tự tạo số liệu
  (mục 5F). Làm sau khi có model mô phỏng.
- `simulation-service` (Java) + `ai-engine` (Python) tách riêng; M3 + M5 ở simulation-service.
- Quy ước mã lỗi 403 / 401 ở mục 1.3. Ngoại lệ có sẵn: giới hạn số lần (OTP, và từ 9/12 đăng nhập mật khẩu sai 5 lần liên tiếp
  → khóa 15 phút) trả **429** (`auth.otp.tooManyAttempts`, `auth.login.tooManyAttempts`) – app mobile cần xử lý.
- **Bảo mật production (9/12)**: `JWT_SECRET` bắt buộc (mục 3.6); OTP chỉ trả trong response khi `SMS_PROVIDER=console` **và**
  `SMS_EXPOSE_OTP=true` (mặc định tắt, `.run/` bật sẵn) – production dùng `twilio`.
- Gió lưu và trả theo **m/s** (service2, M3, M5, ai-engine); FE tự đổi đơn vị theo tùy chọn người dùng.
- `weather_grid_data` giữ 365 ngày; `forecast_archive` giữ lâu dài; quan trắc nạp bù tối đa 30 ngày.

## 7. Bẫy đã gặp

- Spring `@ConfigurationProperties` dạng record phải có **một** constructor (gateway từng không khởi động được).
- Open-Meteo Archive chỉ nhận `end_date` ≤ ngày **UTC** hiện tại (đã chặn trong `TimeUtils.archiveEndDate`).
- Token Google giả lập trong test phải có `iat = exp - 1h` (token "hết hạn" mà `iat > exp` bị loại vì sai định dạng).
- `GlobalExceptionHandler`: lỗi validate trả 400 `error.validation`, chi tiết từng trường ở `errors`, không ở `data`.
- i18next của FE đặt `escapeValue: false`; khi thêm khóa phải thêm cả vi và en.
- Đăng nhập Google xong bị chuyển về trang không mở được → sai `FRONTEND_URL` (mặc định 5173, nhóm chạy 5174).

## 8. Tài liệu chi tiết

- `README.md` (gốc): module, quy ước đặt tên, endpoint từng service, mã lỗi, hạn mức Open-Meteo, biến môi trường, **"Đăng nhập
  Google (SSO)"**, cách chạy.
- `authen-service/README.md` (UC6.6, đăng nhập Google mobile), `service1/README.md`, `service2/README.md` (rất chi tiết, kể cả
  §14 forecast_archive / internal jobs), `simulation-service/README.md`, `hazelcast-service/README.md`.
- `ai-engine/README.md`: kiến trúc, chạy server, hợp đồng API, plugin model, cách UNetEmulator dựng điều kiện ban đầu / áp
  điều chỉnh.
- `ai-training/README.md`: **bài toán mô phỏng / dự báo và thuật toán** (dùng cho báo cáo đồ án), điểm còn mở, hướng dẫn huấn
  luyện Colab / Kaggle, thêm kiến trúc mới.
- `database/mongodb/README.md`: collection, TTL, "Dữ liệu cho huấn luyện AI".
- Repo FE: `README.md` (cấu trúc thư mục, phân quyền, cách đăng nhập) và `AGENTS.md`.
