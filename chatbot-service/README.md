# chatbot-service – Trợ lý AI (Module 4)

Cổng 8086, qua api-gateway: `/api/v1/chat/**`. Web và app mobile dùng chung.

Trả lời về thời tiết, chất lượng không khí, cảnh báo, bão, lũ bằng số liệu thật của service1 / service2; chuẩn bị, chạy và
giải thích mô phỏng what-if qua simulation-service (bằng token của chính người dùng).

## API cho client (web, mobile)

Mọi endpoint cần `Authorization: Bearer <accessToken>`; gửi thêm `Accept-Language: vi | en`. Phản hồi bọc
`{ success, code, message, data }`, bảng dưới chỉ ghi phần `data`. Thời gian là ISO-8601 UTC.

| Method | Đường dẫn (`/api/v1/chat`...) | Body | `data` |
|---|---|---|---|
| GET | `/conversations` | – | `Conversation[]`, mới nhất trước |
| POST | `/conversations` | `{ "title": "..." }` (tùy chọn, ≤ 120 ký tự) | `Conversation` |
| GET | `/conversations/{id}/messages` | – | `Message[]`, cũ trước |
| POST | `/conversations/{id}/messages` | `{ "message": "...", "locale": "vi" }` (≤ 2000 ký tự) | `{ conversation, userMessage, assistantMessage }` |
| DELETE | `/conversations/{id}` | – | `null` (xóa cả tin nhắn) |
| POST | `/conversations/{id}/messages/{messageId}/confirm` | – | `Message` đã cập nhật (chạy mô phỏng) |
| POST | `/conversations/{id}/messages/{messageId}/cancel` | – | `Message` đã cập nhật |

Không phân trang: lịch sử chỉ giữ một tuần.

### Dữ liệu

```json
// Conversation
{ "id": "...", "title": "Thời tiết Đà Nẵng ngày mai", "lastIntent": "WEATHER_FORECAST_HOURLY",
  "createdAt": "2026-11-30T04:00:00Z", "updatedAt": "2026-11-30T04:00:05Z" }

// Message
{ "id": "...", "conversationId": "...", "role": "ASSISTANT", "content": "văn bản nhiều dòng (\n)",
  "intent": "SIMULATION_PROPOSE", "metadata": { "regionCode": "48" }, "createdAt": "2026-11-30T04:00:05Z",
  "pendingAction": {
    "actionType": "RUN_SIMULATION", "status": "PENDING", "scenarioName": "Mô phỏng Đà Nẵng (24h)",
    "targetType": "PROVINCE", "regionCode": "48", "regionName": "Đà Nẵng", "horizonHours": 24,
    "modifications": { "temperature": 2.0 },
    "scenarioId": null, "sessionId": null, "errorMessage": null, "resolvedAt": null } }
```

- `role`: `USER` | `ASSISTANT`. `content` là văn bản thuần, hiển thị giữ xuống dòng.
- `pendingAction` chỉ có ở tin nhắn đề xuất mô phỏng, `null` ở các tin khác. Trường `null` trong ví dụ có thể vắng mặt.
- `modifications`: khóa theo `GET /api/v1/simulation/params`.
- `metadata` chỉ để tham khảo, đừng phụ thuộc vào nó.

### Thẻ xác nhận mô phỏng

1. `pendingAction.status = "PENDING"`: hiện thẻ thông số với nút **Xác nhận** / **Hủy**.
2. Xác nhận → `confirm`. Server đợi tối đa 20 giây. Kết quả trả **200** với `status`:
   - `CONFIRMED`: đã chạy. Nếu `content` báo còn đang chạy, theo dõi `GET /api/v1/simulation/sessions/{sessionId}`.
   - `FAILED`: lý do ở `errorMessage`.
3. Hủy → `status = "CANCELLED"`.

Chỉ tài khoản `RESEARCHER` / `ADMIN` được chạy mô phỏng.

### Lỗi

| HTTP | `code` | Ý nghĩa |
|---|---|---|
| 403 | `gateway.token.expired` / `auth.token.expired` | Access token hết hạn → làm mới token rồi gọi lại |
| 401 | `gateway.token.missing`, `gateway.token.invalid`, `error.unauthorized` | Thiếu / sai token |
| 401 | `chat.action.forbidden` | Không đủ quyền chạy mô phỏng (không phải đăng xuất) |
| 404 | `chat.conversation.notFound` | Hội thoại không tồn tại, của người khác, hoặc đã quá hạn lưu → tải lại danh sách |
| 404 | `chat.message.notFound` | Không tìm thấy tin nhắn |
| 400 | `chat.action.notPending` | Thẻ đã được xác nhận / hủy |
| 400 | `error.validation` | Tin nhắn rỗng hoặc quá dài |

### Lưu ý khi làm app

- Đặt timeout **65 giây** cho gửi tin và xác nhận: câu đầu tiên có thể mất khoảng 10 giây vì model đang nạp.
- Hiện trạng thái "đang trả lời" và khóa nút gửi trong lúc chờ.
- Lịch sử giữ **7 ngày**: tin nhắn tính từ lúc gửi, hội thoại tính từ tin nhắn cuối. Đừng lưu cache lâu hơn.
- Tiêu đề mặc định, nội dung sau khi xác nhận / hủy mô phỏng hiện chỉ có tiếng Việt.

## Hai model, hai việc

| Việc | Model | Ghi chú |
|---|---|---|
| Hiểu câu hỏi (ý định, địa điểm) và **trích thông số mô phỏng** ("mưa gấp đôi", "lạnh đi 4 độ") | Ollama `qwen2.5:3b` (local) | Đầu ra JSON theo schema; mọi giá trị phải có căn cứ trong câu (số đó xuất hiện, hoặc "gấp đôi / một nửa" tương ứng), và người dùng còn thấy thẻ xác nhận trước khi chạy. Ollama tắt thì chỉ còn luật |
| **Viết câu trả lời** (thời tiết, không khí, bão, lũ, cảnh báo, đọc kết quả mô phỏng) | LLM ngoài chuẩn OpenAI-compatible (mặc định Groq `qwen/qwen3.8-27b`) | Chỉ gửi câu hỏi và bảng số liệu, không gửi thông tin tài khoản. Số trong câu trả lời phải có trong bảng; sai / API lỗi / hết hạn mức thì dùng câu mẫu của code. `metadata.writtenBy` = `LLM` hoặc `TEMPLATE` |

Giọng văn và quy tắc ở `constant/AnswerPrompt.java`; bảng số liệu dựng ở `WeatherReplyBuilder` / `FactSheetBuilder`.

## Hiểu câu hỏi

Từ khóa rõ ràng được xử lý bằng luật; câu khác hỏi Qwen2.5-3B qua Ollama (JSON theo schema). Con số và thông số mô phỏng do
code tách, địa danh đối chiếu `administrative_boundaries` / service2. Thiếu thông tin thì hỏi lại. Ollama tắt thì chỉ còn luật.

Đo độ đúng trên `src/test/resources/understanding-cases.tsv` (không chỉnh luật / lời dẫn theo tập `holdout`):

```bash
mvn clean test -pl chatbot-service -am "-DargLine=-Dfile.encoding=UTF-8 -Dchatbot.eval=ollama"
```

## Chạy

Cần MongoDB, service-registry, config-service, api-gateway, service1, service2 (simulation-service nếu dùng mô phỏng) và
Ollama với model đã tải (`ollama pull qwen2.5:3b`).

```bash
java -Djava.net.preferIPv4Stack=true -jar chatbot-service/target/chatbot-service-1.0.0.jar
```

| Biến môi trường | Mặc định | Ý nghĩa |
|---|---|---|
| `OLLAMA_BASE_URL` | `http://localhost:11434` | Địa chỉ Ollama |
| `OLLAMA_MODEL` | `qwen2.5:3b` | Model |
| `GROQ_API_KEY` hoặc `LLM_API_KEY` | (trống) | Khóa LLM ngoài. **Chỉ đặt bằng biến môi trường, không ghi vào file.** Trống thì chatbot dùng câu mẫu |
| `LLM_BASE_URL` / `LLM_MODEL` | `https://api.groq.com/openai/v1` / `qwen/qwen3.8-27b` | Đổi nhà cung cấp chỉ cần đổi hai biến này |
| `LLM_ENABLED` / `LLM_REASONING_EFFORT` | `true` / `none` | Công tắc; mức suy luận (để trống nếu nhà cung cấp không hỗ trợ) |
| `CHAT_RETENTION` | `7d` | Thời gian giữ lịch sử trò chuyện |
