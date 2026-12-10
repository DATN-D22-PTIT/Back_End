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
    "modifications": { "temperature": 2.0 }, "mode": "SHOCK",
    "scenarioId": null, "sessionId": null, "errorMessage": null, "resolvedAt": null } }
```

- `role`: `USER` | `ASSISTANT`. `content` là văn bản thuần, hiển thị giữ xuống dòng.
- `pendingAction` chỉ có ở tin nhắn đề xuất mô phỏng, `null` ở các tin khác. Trường `null` trong ví dụ có thể vắng mặt.
- `modifications`: khóa theo `GET /api/v1/simulation/params`.
- `mode` (9/12): `SHOCK` = áp một lần lúc bắt đầu (mặc định), `SUSTAINED` = duy trì suốt thời gian mô phỏng (khi người dùng
  nói "giữ / duy trì..."). Hỏi kết quả phiên mô phỏng được cho **mọi tỉnh** (phiên chạy từ 8/12 có kết quả đủ 34 tỉnh), câu
  trả lời nêu tỉnh đó có thuộc vùng kịch bản hay không.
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

## Cách chatbot trả lời (agent)

Mỗi câu hỏi đi qua **agent**: LLM tự hiểu ý và chọn công cụ, thay vì code đoán ý bằng từ khóa.

1. `gpt-oss-120b` (Groq) nhận câu hỏi, vài lượt hội thoại gần nhất và danh sách công cụ, rồi chọn công cụ + tham số. Có thể gọi
   nhiều công cụ trong một lượt. Thiếu thông tin (vd. chưa có địa điểm) thì hỏi lại; ngoài phạm vi thì từ chối.
2. Code chạy công cụ bằng **token của chính người dùng** (giữ phân quyền): `get_weather`, `compare_yesterday`,
   `get_air_quality`, `get_hazards` (cảnh báo / bão / lũ), `propose_simulation`, `explain_simulation`. Kết quả là số liệu thật.
3. `qwen3.8-27b` (Groq) viết câu trả lời từ số liệu đó (không có số liệu thì chỉ trả lời / hỏi lại).
4. **Kiểm tra:** mọi con số trong câu trả lời phải có trong số liệu công cụ, câu hỏi hoặc hội thoại; sai thì bỏ.
5. Mô phỏng chỉ **tạo thẻ chờ xác nhận**; người dùng bấm mới chạy. Kiểm tra khoảng giá trị, giới hạn giờ và quyền (RESEARCHER /
   ADMIN) vẫn do code làm (`SimulationProposer`).

**Dự phòng:** chưa có khóa, tắt `CHAT_AGENT_ENABLED`, hết hạn mức (HTTP 429), lỗi, hoặc câu trả lời bị loại thì chatbot lùi về
luồng luật (câu mẫu của code), nên không bao giờ chết hẳn. Bước hiểu câu hỏi của luồng luật:
1. **Agent cục bộ** (`LocalAgent`, model `weathertwin-agent` trên Ollama = Qwen2.5-3B fine-tune, xem
   [`ai-training/chatbot`](../ai-training/chatbot/README.md)): cùng prompt + công cụ với agent chính nhưng **chỉ** được chọn
   một công cụ + tham số, hoặc trả đúng một câu mẫu (`LocalAgent.REPLY_KEYS`). Văn bản tự do bị bỏ; địa danh không có trong câu
   hỏi / hội thoại bị bỏ; số liệu và câu trả lời vẫn do luồng luật lấy / viết. Chỉ dùng cho tiếng Việt.
   Code chặn thêm các lỗi chọn sai của model: câu gọi đích danh bão / lũ không bị trả thành cảnh báo chung; sau khi có kết quả
   mô phỏng, câu hỏi ảnh hưởng / thay đổi hoặc câu hỏi tiếp không nêu mức mới đọc kết quả phiên (không tự tạo kịch bản mới); câu
   đã có tỉnh mà model vẫn hỏi lại địa điểm thì để luồng luật trả lời.
2. Không dùng được (tắt `CHAT_LOCAL_AGENT_ENABLED`, chưa có model, model trả gì khác) thì từ khóa + Ollama `qwen2.5:3b`.

`metadata.understoodBy` = `AGENT` khi agent chính trả lời (`metadata.tools` là danh sách công cụ đã gọi), `LOCAL_AGENT` khi agent
cục bộ hiểu câu hỏi, còn lại `KEYWORD` / `CONTEXT` / `LLM`.

**Chỉnh hành vi bằng chữ, không sửa code:** toàn bộ luật nằm trong [`prompts/agent-system.md`](src/main/resources/prompts/agent-system.md)
(giọng văn, phạm vi, khi nào hỏi lại). Đặt `CHAT_AGENT_PROMPT_FILE` trỏ tới một bản sao để sửa mà không cần build (đọc lại mỗi
lượt). Giọng văn của bước viết ở `constant/AnswerPrompt.java`. Thêm khả năng mới = thêm một công cụ trong `AgentTools` và một
nhánh trong `AgentToolExecutor`.

**Hạn mức Groq (gói miễn phí, đo qua header):** 1.000 lượt gọi / ngày, 8.000 token / phút. Mỗi câu hỏi có công cụ tốn khoảng
2 lượt gọi, ~2.500 token, nên khoảng 3 câu / phút và ~500 câu / ngày. Vượt thì tự dùng luồng dự phòng.

## Đo chất lượng

| Bộ câu | Đo gì | Lệnh |
|---|---|---|
| `agent-cases.tsv` (dev, ~70 câu), `agent-holdout.tsv` (câu chưa dùng để chỉnh prompt) | Agent chọn đúng công cụ và tham số (gọi Groq thật, ~15 phút) | `mvn test -pl chatbot-service -am -Dtest=AgentEvalTest "-DargLine=-Dchatbot.eval=agent -Dchatbot.eval.cases=agent-holdout.tsv"` (cần `GROQ_API_KEY`). Báo cáo có khoảng tin cậy Wilson 95%, kết quả theo nhóm (cột 5, tùy chọn) và độ trễ. Giới hạn gói miễn phí Groq của model agent `openai/gpt-oss-120b`: **200.000 token/ngày** (cửa sổ trượt 24 giờ, theo thông báo 429 của Groq ngày 3/12/2026), ngoài 1.000 lượt/ngày và 8.000 token/phút; mỗi câu đo ~1.500 token nên một ngày đo được ~130 câu, chat thử dùng chung hạn mức. Kết quả từng câu ghi ngay vào `chatbot-service/eval-results/agent-eval-<bộ câu>.progress.tsv`: bị ngắt / hết hạn mức Groq thì chạy lại cùng lệnh để đo tiếp phần còn lại (câu lỗi API ghi ERROR, không tính điểm; `-Dchatbot.eval.restart=true` để đo lại từ đầu); báo cáo ở `eval-results/agent-eval-<bộ câu>.txt`. Bộ câu thật cho đồ án: điền theo `agent-real-template.tsv` (người viết không xem prompt, hai người gán nhãn độc lập, khóa trước khi đo, đo một lần). Số trên dev / holdout do tác giả viết, chỉ để chỉnh prompt, không dùng làm kết quả báo cáo |
| Như trên, model trên Ollama | Agent cục bộ (fine-tune) hoặc model gốc, cùng prompt / công cụ / cách chấm, không tốn hạn mức | `mvn test -pl chatbot-service -am -Dtest=AgentEvalTest "-DargLine=-Dchatbot.eval=local-agent -Dchatbot.eval.cases=agent-synthetic-sample.tsv"` (mặc định model `weathertwin-agent`; thêm `-Dchatbot.eval.model=qwen2.5:3b` để đo model gốc). Kết quả ghi riêng theo model: `eval-results/agent-eval-<model>-<bộ câu>.txt` |
| `agent-synthetic-sample.tsv` (200 câu mẫu phân tầng của bộ 2.000 câu tổng hợp), `agent-synthetic-followup-ctx.tsv` (18 câu hỏi tiếp của mẫu đó, ngữ cảnh có câu trả lời thật của hệ thống) | Như trên. Bộ 2.000 câu do AI sinh, nhãn chưa có người độc lập duyệt. Ngữ cảnh gốc chỉ có câu người dùng hỏi trước (không có câu bot trả lời, khác chatbot thật) nên nhóm hỏi tiếp của bộ 200 câu bị đo thấp hơn thực tế; bộ `followup-ctx` bổ sung câu trả lời do `ContextReplyExportTest` sinh (luồng luật, số liệu thật ngày sinh) | Sinh lại: xem `ai-training/chatbot/README.md` |
| `understanding-cases.tsv` | Luồng dự phòng hiểu câu hỏi (luật + Ollama) | `mvn test -pl chatbot-service -am -Dtest=UnderstandingEvalTest "-DargLine=-Dchatbot.eval=ollama"` |

Sửa prompt theo **nguyên tắc chung**, không thêm riêng từng câu; thấy sai thì thêm câu vào bộ holdout rồi đo lại.

## Hiểu câu hỏi (luồng dự phòng)

Từ khóa rõ ràng được xử lý bằng luật; câu khác hỏi Qwen2.5-3B qua Ollama (JSON theo schema). Con số và thông số mô phỏng do
code tách, địa danh đối chiếu `administrative_boundaries` / service2. Thiếu thông tin thì hỏi lại. Ollama tắt thì chỉ còn luật.

## Chạy

Cần MongoDB, service-registry, config-service, api-gateway, service1, service2 (simulation-service nếu dùng mô phỏng) và
Ollama với model đã tải (`ollama pull qwen2.5:3b`).

```bash
java -Djava.net.preferIPv4Stack=true -jar chatbot-service/target/chatbot-service-1.0.0.jar
```

| Biến môi trường | Mặc định | Ý nghĩa |
|---|---|---|
| `OLLAMA_BASE_URL` | `http://localhost:11434` | Địa chỉ Ollama |
| `OLLAMA_MODEL` | `qwen2.5:3b` | Model hiểu câu hỏi của luồng từ khóa |
| `CHAT_LOCAL_AGENT_ENABLED` / `CHAT_LOCAL_AGENT_MODEL` | `true` / `weathertwin-agent` | Agent cục bộ (model fine-tune trên Ollama); chưa tạo model thì tự bỏ qua |
| `GROQ_API_KEY` hoặc `LLM_API_KEY` | (trống) | Khóa LLM ngoài. **Chỉ đặt bằng biến môi trường, không ghi vào file.** Trống thì chatbot dùng câu mẫu |
| `LLM_BASE_URL` / `LLM_MODEL` | `https://api.groq.com/openai/v1` / `qwen/qwen3.8-27b` | Đổi nhà cung cấp chỉ cần đổi hai biến này |
| `LLM_ENABLED` / `LLM_REASONING_EFFORT` | `true` / `none` | Công tắc; mức suy luận (để trống nếu nhà cung cấp không hỗ trợ) |
| `LLM_AGENT_MODEL` / `LLM_AGENT_REASONING_EFFORT` | `openai/gpt-oss-120b` / `low` | Model chọn công cụ (cần gọi công cụ tốt) |
| `CHAT_AGENT_ENABLED` / `CHAT_AGENT_WRITER_ENABLED` | `true` / `true` | Bật agent; để model `LLM_MODEL` viết văn |
| `CHAT_AGENT_PROMPT_FILE` | (trống) | File prompt ngoài, sửa không cần build |
| `CHAT_RETENTION` | `7d` | Thời gian giữ lịch sử trò chuyện |
