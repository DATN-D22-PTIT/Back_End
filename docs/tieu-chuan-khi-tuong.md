# Tiêu chuẩn khí tượng dùng trong hệ thống

**Nguyên tắc: hệ thống không được tự đặt ngưỡng hay nhãn.** Mọi phân loại (nắng nóng, rét hại, mưa to, chỉ số UV, cấp gió...) phải trích
đúng một văn bản dưới đây. Đại lượng nào chưa có tiêu chuẩn (độ ẩm, "nóng / lạnh / oi / dễ chịu", trang phục, mang ô, đi chơi...)
thì hệ thống **không đánh giá**, chỉ nêu số liệu. Mọi nội dung ở đây tra cứu ngày **02/12/2026**; mục "Mức kiểm chứng" cho biết đã
kiểm đến đâu, hãy đối chiếu lại văn bản gốc trước khi đưa vào báo cáo.

Ký hiệu: ✅ đã đọc nguyên văn từ nguồn chính thống · ⚠ đã đọc nhưng chỉ một nguồn hoặc nguồn không phải cổng chính thức · ❌ chưa tìm
thấy / chưa kiểm chứng.

## 1. Đang dùng trong chatbot (`MeteoStandards`)

| Phân loại | Tiêu chí (nguyên văn / theo văn bản) | Nguồn | Mức kiểm chứng |
|---|---|---|---|
| Nắng nóng | "Nắng nóng là hiện tượng thời tiết khi nhiệt độ không khí cao nhất trong ngày vượt quá 35°C." (Điều 5 khoản 21) | Quyết định 18/2021/QĐ-TTg ngày 22/04/2021 | ⚠ một nguồn (caselaw.vn), có lỗi OCR nhỏ |
| Rét hại | "Rét hại là hiện tượng thời tiết khi nhiệt độ không khí trung bình ngày xuống dưới 13°C." (Điều 5 khoản 18) | như trên | ⚠ |
| Mưa to / rất to | "Mưa lớn là hiện tượng mưa với tổng lượng mưa đạt trên 50 mm trong 24 giờ, trong đó mưa với tổng lượng mưa từ trên 50 mm đến 100 mm trong 24 giờ là mưa to, mưa với tổng lượng mưa trên 100 mm trong 24 giờ là mưa rất to." (Điều 5 khoản 17) | như trên | ⚠ |
| Chỉ số UV | UVI làm tròn tới số nguyên; Moderate 3–5, High 6–7, Very high 8–10, Extreme 11+; "Above the threshold value of 3, protection is necessary, and this message should be reinforced at UVI values of 8 and above." Dưới 3: nguy cơ hạn chế, thông thường không cần biện pháp bảo vệ | WHO/WMO/UNEP/ICNIRP, *Global Solar UV Index: A Practical Guide* (2002), Table 1, tr. 6 và 8 | ✅ đọc nguyên văn PDF; ⚠ bản trích ghi mức Low là "<2" (không phủ giá trị 2) nên hệ thống chỉ nói "dưới 3" |
| Cấp gió Beaufort | Cận dưới (hải lý/giờ) của cấp 0–12: 0, 1, 4, 7, 11, 17, 22, 28, 34, 41, 48, 56, 64 | Met Office (Anh), trang Beaufort scale | ✅ đọc nguyên bảng; ⚠ bảng m/s của nguồn làm tròn nên chồng lấn, hệ thống quy đổi m/s sang hải lý/giờ (1 hải lý/giờ = 1852/3600 m/s theo định nghĩa hải lý), làm tròn tới số nguyên rồi tra bảng |

Số liệu đầu vào là **dự báo của mô hình** (Open-Meteo), không phải quan trắc hay bản tin chính thức. Lượng mưa của dự báo là tổng trong
**ngày dương lịch**, còn văn bản tính theo **24 giờ**; hệ thống ghi chú điều này trong bảng số liệu.

URL đã đọc:
- Quyết định 18/2021/QĐ-TTg: https://caselaw.vn/van-ban-phap-luat/364101-quyet-dinh-so-18-2021-qd-ttg-ngay-22-04-2021-cua-thu-tuong-chinh-phu-quy-dinh-ve-du-bao-canh-bao-truyen-tin-thien-tai-va-cap-do-rui-ro-thien-tai
  (thuvienphapluat.vn trả 403 nên chưa đối chiếu nguồn thứ hai; nên mở bản trên cổng thuvienphapluat.vn / vanban.chinhphu.vn để so).
- WHO UV Index: https://www.icnirp.org/cms/upload/publications/ICNIRPWHOSolarUVI.pdf (trang giới thiệu: https://www.who.int/publications/i/item/9241590076)
- Beaufort (Met Office): https://weather.metoffice.gov.uk/guides/coast-and-sea/beaufort-scale

## 2. Những gì văn bản KHÔNG có (nên không dùng làm nhãn)

- **"Nắng nóng gay gắt", "nắng nóng đặc biệt gay gắt"**: QĐ 18/2021 không định nghĩa; cụm sau chỉ xuất hiện một lần ở Điều 19
  khoản 1 điểm b (tần suất bản tin). Ngưỡng 37°C / 39°C / 41°C chỉ có trong các điều khoản **cấp độ rủi ro** (Điều 47), kèm số ngày
  kéo dài và vùng, không phải tên gọi.
- **"Rét đậm"**: cụm này không có trong QĐ 18/2021 (chỉ có "rét hại" dưới 13°C). Ngưỡng 15°C cho rét đậm chưa tìm thấy văn bản.
- **Gió mạnh trên đất liền**: văn bản chỉ định nghĩa "gió mạnh trên biển" (từ cấp 6 theo thang Bô-pho, Điều 5 khoản 5; Điều 50).
- **Mưa nhỏ, mưa vừa**: không có trong QĐ 18/2021. Các nguồn thứ cấp (đài KTTV địa phương, báo) ghi mưa vừa 16–50 mm/24 giờ nhưng mâu
  thuẫn nhau về mưa nhỏ (5–15 mm so với 0,3–3,0 mm/12 giờ) và chưa tìm thấy văn bản chính thức ⇒ chưa dùng.
- **Mưa lớn theo 3 giờ**: không có (Điều 44 chỉ có mốc 12 giờ và 24 giờ).
- **Cấp độ rủi ro** (Điều 44, 47, 50, 53): phụ thuộc số ngày kéo dài, vùng và phạm vi; hệ thống chưa tính, chỉ đối chiếu ngưỡng định nghĩa.

## 3. Chất lượng không khí

VN_AQI chính thức: Quyết định 1459/QĐ-TCMT ngày 12/11/2019 (Tổng cục Môi trường), đọc nguyên văn PDF 11 trang
(https://cem.gov.vn/storage/news_file_attach/QD%201459%20TCMT%20ngay%2012.11.2019%20AQI.pdf) ✅.

| Khoảng AQI | Chất lượng không khí | Màu |
|---|---|---|
| 0–50 | Tốt | Xanh |
| 51–100 | Trung bình | Vàng |
| 101–150 | Kém | Da cam |
| 151–200 | Xấu | Đỏ |
| 201–300 | Rất xấu | Tím |
| 301–500 | Nguy hại | Nâu |

Điểm gãy nồng độ (µg/m³) của PM2.5: 0, 25, 50, 80, 150, 250, 350, ≥500 ứng với AQI 0, 50, 100, 150, 200, 300, 400, 500; PM10: 0, 50,
150, 250, 350, 420, 500, ≥600. AQI giờ của PM2.5, PM10 dùng **Nowcast** 12 giờ; AQI ngày dùng trung bình 24 giờ; giá trị cuối là **lớn
nhất** của các thông số; phải có ít nhất PM10 hoặc PM2.5; tính từ số liệu **trạm quan trắc tự động**.

**Hệ thống chưa có VN_AQI.** `service1` lấy `us_aqi` do mô hình CAMS tính (Open-Meteo); từ 08/12/2026 tên mức là tên của US EPA /
AirNow (mục 4), không còn dùng tên mức VN_AQI. Chatbot chỉ nêu "chỉ số US AQI (mô hình CAMS)" và **không khuyến cáo sức khỏe**. Muốn có VN_AQI phải tính theo QĐ 1459
từ nồng độ (cần số liệu theo giờ để làm Nowcast) và nói rõ là ước tính từ mô hình, không phải công bố chính thức.

## 4. Nguồn bổ sung cho `service1` (tra cứu 08/12/2026)

| Phân loại | Tiêu chí | Nguồn | Mức kiểm chứng |
|---|---|---|---|
| Sương mù | Tầm nhìn dưới 1 km (phân biệt với mù / mist) | WMO International Cloud Atlas: https://cloudatlas.wmo.int/en/fog-compared-with-mist.html, https://cloudatlas.wmo.int/en/fog-as-seen-from-aircraft.html | ⚠ đọc qua công cụ tóm tắt trang, chưa chép nguyên văn |
| Trạng thái biển | Mã WMO 3700 theo độ cao sóng: 0 calm (glassy) 0; 1 calm (rippled) 0–0,1 m; 2 smooth 0,1–0,5; 3 slight 0,5–1,25; 4 moderate 1,25–2,5; 5 rough 2,5–4; 6 very rough 4–6; 7 high 6–9; 8 very high 9–14; 9 phenomenal trên 14. Giá trị đúng cận thuộc mã thấp hơn | Bảng mã 3700 (NOAA NODC): https://www.nodc.noaa.gov/OC5/WOD/CODES/s_18_sea_state.html | ⚠ một nguồn (bản sao bảng WMO của NOAA) |
| Sóng lớn | "Sóng lớn là những con sóng trên biển có độ cao từ 2 m trở lên…" (Điều 5 khoản 13) | QĐ 18/2021/QĐ-TTg: https://luatvietnam.vn/tai-nguyen/quyet-dinh-18-2021-tt-ttg-du-bao-canh-bao-truyen-tin-thien-tai-va-cap-do-rui-ro-thien-tai-201322-d1.html | ⚠ đọc nguyên văn khoản 13 (09/12/2026) trên luatvietnam.vn, chưa đối chiếu nguồn thứ hai |
| Dông (định nghĩa) | "Dông là hiện tượng thời tiết khi có sự phóng điện của đám mây, biểu hiện bằng tia chớp hoặc tiếng sấm." (Điều 3 khoản 8). Không có ngưỡng CAPE / LI | Thông tư 25/2022/TT-BTNMT: https://luatvietnam.vn/tai-nguyen/thong-tu-25-2022-tt-btnmt-244581-d1.html | ⚠ đọc nguyên văn khoản 8 (09/12/2026); phần còn lại của Thông tư chưa đọc hết |
| Tên mức US AQI | Good 0–50, Moderate 51–100, Unhealthy for Sensitive Groups 101–150, Unhealthy 151–200, Very Unhealthy 201–300, Hazardous 301 trở lên | US EPA / AirNow, "AQI Basics": https://www.airnow.gov/aqi/aqi-basics/ | ✅ đọc nguyên bảng (08/12/2026) |
| Áp thấp nhiệt đới / bão | Áp thấp nhiệt đới: sức gió mạnh nhất cấp 6–7; bão: từ cấp 8 | QĐ 18/2021/QĐ-TTg Điều 5 | ⚠ chỉ đọc được đoạn trích (thuvienphapluat); bảng cấp bão mạnh / rất mạnh / siêu bão chưa đọc được bản gốc nên **không dùng** |

Cấp Beaufort dùng chung bảng Met Office ở mục 1 (service1: `BeaufortUtils`, đổi km/h sang hải lý/giờ bằng 1 hải lý = 1,852 km).

## 5. Đã xử lý trong hệ thống (08/12/2026)

| Chỗ | Trước | Sau |
|---|---|---|
| `service1` nắng nóng | 35 / 37 / 39 °C với tên "gay gắt", "đặc biệt gay gắt" | Chỉ `HEAT` "Nắng nóng (trên 35°C)" khi Tmax vượt quá 35 °C (mục 1) |
| `service1` rét | "Rét đậm" ≤ 15 °C, "rét hại" ≤ 13 °C | Chỉ `COLD_SEVERE` "Rét hại" khi trung bình ngày dưới 13 °C (mục 1) |
| `service1` mưa | "Mưa lớn / rất lớn" ≥ 50 / 100 mm | "Mưa to" trên 50 mm, "mưa rất to" trên 100 mm / 24 giờ (mục 1) |
| `service1` gió | 39 / 62 km/h, tính cả gió giật | Cấp Beaufort của tốc độ gió (cấp 6 / cấp 8, bảng Met Office), không tính gió giật; không gọi là cảnh báo chính thức trên đất liền |
| `service1` nồm ẩm, dông sét, sương muối | Ngưỡng kinh nghiệm | **Bỏ** (chưa có văn bản) |
| `service1` sương mù | Ngưỡng kinh nghiệm | Giữ ngưỡng 1 km, ghi nguồn WMO (mục 4) |
| `service1` biển động, `seaState` | ≥ 2,5 / ≥ 4 m, cận "<" | (09/12) "Sóng lớn" khi sóng **từ 2 m** (QĐ 18 khoản 13); mức DANGER trên 4 m = mã WMO 6 trở lên; `seaState` chỉ ghi mã WMO 3700 và khoảng độ cao (bản tiếng Việt không tự dịch tên mức), cận thuộc mã thấp hơn (mục 4). Bảng "biển động / biển động mạnh" theo độ cao sóng chưa tìm thấy trong văn bản nên không dùng |
| `service2` `thunderRisk` + FE (huy hiệu, biểu tượng sét, mức màu CAPE) | 5 mức NONE…VERY_HIGH theo CAPE 300 / 1000 / 2500 / 3500 J/kg, LI −2 / −6 | (09/12) **Bỏ** (không có văn bản; TT 25/2022 chỉ định nghĩa dông là có sấm / chớp). Giữ số liệu CAPE / LI / CIN kèm định nghĩa; dông chỉ hiện theo mã thời tiết WMO 95 / 96 / 99 của nguồn dự báo |
| Thông báo cảnh báo của `service1` | Có câu khuyên (hạn chế ra ngoài...) | (09/12) Chỉ nêu loại cảnh báo, nơi và thời gian |
| `service1` `StormCategory` | 6 mức, "siêu bão từ cấp 14" | 3 mức: `LOW` / `TROPICAL_DEPRESSION` (cấp 6–7) / `STORM` (từ cấp 8), tính khi trả API, không lưu |
| `service1` AQI | Tên mức VN_AQI (Kém, Xấu...) cho US AQI | Tên mức của US EPA / AirNow (dịch nguyên nghĩa: "Không tốt cho nhóm nhạy cảm"...) (mục 4) |
| `service1` mưa giờ đi làm | Kết luận "khô ráo / có thể mưa" (30 % / 60 %) | Chỉ nêu xác suất và lượng mưa; thông báo `RAIN_ALERT` gửi khi xác suất ≥ 60 % (ngưỡng **gửi thông báo** do nhóm chọn, không phải phân loại) và bỏ câu "Nhớ mang theo áo mưa" |

Còn lại cần xem: chatbot: nhận xét của LLM đã cấm trong prompt, cần đo định kỳ trên câu hỏi thật. QĐ 18/2021 mới đọc qua
caselaw.vn và luatvietnam.vn (thuvienphapluat.vn chặn truy cập tự động) – nên đối chiếu bản trên vanban.chinhphu.vn trước khi nộp.
