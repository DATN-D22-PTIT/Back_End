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

**Hệ thống chưa có VN_AQI.** `service1` lấy `us_aqi` do mô hình CAMS tính (Open-Meteo) mà gắn tên mức tiếng Việt của VN_AQI. Vì vậy
chatbot chỉ nêu "chỉ số US AQI (mô hình CAMS)" và **không gán tên mức hay khuyến cáo sức khỏe**. Muốn có VN_AQI phải tính theo QĐ 1459
từ nồng độ (cần số liệu theo giờ để làm Nowcast) và nói rõ là ước tính từ mô hình, không phải công bố chính thức.

## 4. Chỗ trong hệ thống cần xử lý (chưa sửa, cần quyết định)

| Chỗ | Vấn đề | Hướng |
|---|---|---|
| `service1` AQI (`airQuality.level.*`, `app.air-quality.levels`) | Gắn tên mức VN_AQI cho US AQI | Đổi nhãn thành "US AQI" hoặc tính VN_AQI đúng QĐ 1459 |
| `service1` cảnh báo `app.advisory.heat` (35 / 37 / 39) và `cold` (15 / 13), chú thích "theo QĐ 18/2021" | Tên "gay gắt", "đặc biệt gay gắt", "rét đậm" không có trong QĐ 18/2021 | Đổi tên cho đúng văn bản, hoặc dẫn đúng văn bản khác (nếu có) |
| `service1` gió `strong-wind` (39 km/h = "cấp 6") | Bảng Beaufort của các nguồn khác nhau về km/h; theo Met Office cấp 6 bắt đầu từ 22 hải lý/giờ (khoảng 40,7 km/h). QĐ 18/2021 chỉ nói gió mạnh trên **biển** | Chọn một nguồn, ghi rõ; không gọi là cảnh báo đất liền theo QĐ 18 |
| `service1` `StormCategory` (6 mức) | Ngưỡng chưa ghi nguồn | Ghi nguồn hoặc bỏ nhãn |
| `service1` nồm ẩm, sương mù, sương muối | Ngưỡng theo "kinh nghiệm" (chú thích cấu hình) | Ghi rõ là ước lượng của nhóm, hoặc tìm văn bản |
| `service2` `thunderRisk` | Ngưỡng nhãn chưa kiểm chứng nguồn | Kiểm tra README service2 |
| Chatbot: nhận xét của LLM | LLM có thể tự thêm tính từ chủ quan | Đã cấm trong prompt; đo định kỳ trên câu hỏi thật |
