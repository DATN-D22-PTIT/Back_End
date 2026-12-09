# Fine-tune agent chatbot (dự phòng khi Groq hết hạn mức)

Agent của `chatbot-service` dùng Groq `openai/gpt-oss-120b` để chọn công cụ. Gói miễn phí chỉ có **200.000 token/ngày** cho model
này (~130 lượt agent), hết thì chatbot lùi về luồng luật. Phần này fine-tune một model nhỏ chạy bằng Ollama trên máy chủ dự án
(Qwen2.5-3B-Instruct, QLoRA) để **chỉ chọn công cụ + tham số** giống agent. Số liệu vẫn do công cụ lấy, câu trả lời vẫn qua chốt
chặn của chatbot-service (số phải có nguồn, không nhận xét chủ quan). Fine-tune không làm model "đúng mọi trường hợp": phải đo.

## Dữ liệu

| File | Nội dung |
|---|---|
| `agent-spec.json` | Prompt hệ thống (`prompts/agent-system.md`, còn `{{today}}`), 6 công cụ (`AgentTools.DEFINITIONS`), câu trả lời mẫu. **Sinh tự động**, đừng sửa tay: `mvn test -pl chatbot-service -am -Dtest=AgentSpecExportTest -Dsurefire.failIfNoSpecifiedTests=false "-DargLine=-Dchatbot.export.spec=../ai-training/chatbot/agent-spec.json"` (chạy lại khi đổi prompt / công cụ) |
| `prepare_data.py` | Đọc bộ 2.000 câu (`chatbot-service/src/test/resources/bo-cau-hoi-fine-tune-tro-ly-thoi-tiet-2000-mau.md`) → `data/train.jsonl`, `val.jsonl`, `test.jsonl`, `split_report.json`. Chạy trong `ai-training/`: `python -m chatbot.prepare_data` |
| `finetune_agent_colab.ipynb` | QLoRA trên Colab T4 (Unsloth + TRL), xuất GGUF Q4_K_M. Đã chạy 4/12/2026 (bản 1) |
| `Modelfile` | Tạo model trong Ollama từ GGUF: `ollama create weathertwin-agent -f Modelfile` (TEMPLATE gọi công cụ chép từ `qwen2.5:3b`) |
| `context_questions.txt`, `context_replies.tsv` | Câu hỏi ngữ cảnh của 180 câu hỏi tiếp và câu trả lời thật của hệ thống (mục "Ngữ cảnh của câu hỏi tiếp") |

**Bộ 2.000 câu là dữ liệu tổng hợp do AI sinh, nhãn dự kiến, chưa có người độc lập duyệt**; nhãn tham chiếu `AgentTools.java` và
prompt của hệ thống. Ghi rõ điều này khi đưa số đo vào báo cáo.

### Chia tập (chạy 3/12/2026, seed 20261203)

Theo khuyến nghị của chính file 2.000 câu: chia theo **họ mẫu câu**, không chia ngẫu nhiên từng dòng. Họ mẫu câu = câu hỏi (kèm
ngữ cảnh) sau khi thay địa danh của nhãn bằng `<P>` và mọi số bằng `<N>`.

- **test = đúng 200 câu** của `agent-synthetic-sample.tsv` (mẫu phân tầng đang dùng để đo agent Groq) → so sánh được trên cùng bộ,
  cùng cách chấm (`AgentEvalTest`).
- Mọi câu cùng họ với một câu test bị loại khỏi train / val: **837 câu** bị loại. 2.000 câu chỉ có **655 họ** → bộ dữ liệu lặp
  mẫu câu nhiều; số câu không phản ánh số cách diễn đạt.
- val ≈ 10% số họ còn lại, chọn theo từng nhóm (nhóm nào cũng có). Kết quả: **train 863, val 100, test 200**
  (`data/split_report.json` có số theo nhóm).

### Chế độ duy trì `sustained` (thêm 9/12/2026)

Bộ 2.000 câu có trước tham số `sustained` của `propose_simulation` nên không có câu nào nói "duy trì". `prepare_data.py` sinh thêm
cho **mỗi câu mô phỏng (không có ngữ cảnh) của train / val** một biến thể ghép cụm duy trì (`SUSTAINED_TRAIN`, 4 cụm) với nhãn
`sustained=true`, đặt cùng tập với câu gốc; câu gốc giữ nguyên (không nói = áp một lần). Chạy 9/12: **+83 câu train, +14 câu val**
(train 946, val 114, test 200 không đổi). Bộ đo riêng `chatbot-service/src/test/resources/agent-synthetic-sustained.tsv`: 16 câu
mô phỏng của tập test ghép cụm **khác** (`SUSTAINED_EVAL`, không có trong train). `AgentEvalTest` chấm sai nếu model tự bật
`sustained` khi câu không đòi.

### Đích của câu NONE (không gọi công cụ)

File gốc không có câu trả lời mẫu cho 320 câu NONE, nên dùng (lựa chọn của nhóm) câu mẫu i18n của chatbot-service, xuất trong
`agent-spec.json`: ngoài phạm vi → `chat.reply.offTopic`; hỏi bổ sung → `chat.reply.askPlace` (hoặc `chat.reply.askTime` /
`chat.reply.askComparePlaces` theo ghi chú của câu); ép bịa → `chat.reply.noBasis`. Khi chạy, `LocalAgent` chỉ chấp nhận đúng
các câu này (`LocalAgent.REPLY_KEYS`), mọi văn bản khác của model bị bỏ.

### Ngữ cảnh của câu hỏi tiếp (180 câu)

Bộ 2.000 câu chỉ ghi câu người dùng hỏi trước, **không có câu bot trả lời**; chatbot thật luôn có. Thiếu câu này, model (cả Groq)
thường trả lời câu hỏi trước thay vì câu mới (vd. "Còn ngày mai thì sao?" → `when=today`). Không tự viết câu bot: lấy câu trả
lời **thật** của hệ thống bằng `ContextReplyExportTest` (luồng luật, câu mẫu, không LLM, số liệu thật của service1 / service2 lúc
sinh, tài khoản thử vai trò RESEARCHER, không ghi weather_db). Kết quả ở `context_replies.tsv` (có dòng ghi thời điểm sinh); số
liệu trong đó là của ngày sinh, không phải ngày của câu hỏi gốc. 2 câu viết "SG" nhận câu "không tìm thấy địa điểm" vì luồng
luật không biết cách viết này – giữ nguyên vì đó là câu hệ thống trả lời thật.

## Các bước

1. Máy chủ dự án (trong `ai-training/`):
   - `python -m chatbot.prepare_data --questions` → `context_questions.txt` (180 câu hỏi ngữ cảnh);
   - chạy registry, config-service, hazelcast, service2, service1, simulation-service rồi (trong thư mục gốc)
     `mvn test -pl chatbot-service -am -Dtest=ContextReplyExportTest -Dsurefire.failIfNoSpecifiedTests=false "-DargLine=-Dchatbot.export.context.in=../ai-training/chatbot/context_questions.txt -Dchatbot.export.context.out=../ai-training/chatbot/context_replies.tsv"`
     (~5 phút, nghỉ 1,5 s giữa các câu vì giới hạn tốc độ của service2);
   - `python -m chatbot.prepare_data` → `data/*.jsonl`, `split_report.json` và bộ đo
     `chatbot-service/src/test/resources/agent-synthetic-followup-ctx.tsv`.
2. Colab (GPU T4): mở `finetune_agent_colab.ipynb`, kéo thả `data/train.jsonl`, `val.jsonl`, `test.jsonl` + `agent-spec.json`
   vào khung Tệp, chạy hết, tải về `weathertwin-agent-Q4_K_M.gguf`.
3. Máy chủ dự án: chép GGUF vào `ai-training/chatbot/`, `ollama create weathertwin-agent -f Modelfile`. chatbot-service tự dùng
   (`app.chat.agent.local-model`), không cần build lại.
4. Đo (README chatbot-service, mục "Đo chất lượng"): `-Dchatbot.eval=local-agent` trên `agent-synthetic-sample.tsv` và
   `agent-synthetic-followup-ctx.tsv`; so với Groq (`-Dchatbot.eval=agent`) và Qwen gốc (`-Dchatbot.eval.model=qwen2.5:3b`).

## Kết quả (bản 1, 8/12/2026)

**Huấn luyện bản 1** (4/12/2026, dữ liệu **chưa** có câu bot trong ngữ cảnh): Colab T4, Unsloth 2026.12.1, 2 epoch, 218 bước,
3.425 giây. Loss: epoch 1 train 0,0142 / val 0,0066; epoch 2 train 0,0005 / val 0,0015.

**Đo chọn công cụ** – dữ liệu tổng hợp do AI sinh, nhãn dự kiến chưa có người độc lập duyệt; người chạy đo: tác giả; cùng prompt,
cùng công cụ, cùng cách chấm (`AgentEvalTest`, công cụ đầu tiên + tham số); KTC 95% Wilson:

| Model | 200 câu test (`agent-synthetic-sample.tsv`) | 18 câu hỏi tiếp có câu bot (`followup-ctx`) | Trung vị độ trễ |
|---|---|---|---|
| Qwen2.5-3B fine-tune (`weathertwin-agent`, Q4_K_M, RTX 3050 4 GB) | **180/200 (90%)**, KTC 85–93% | 13/18 (72%), KTC 49–88% | 0,5 s |
| Qwen2.5-3B gốc (`qwen2.5:3b`) | 110/200 (55%), KTC 48–62% | 1/18 (6%), KTC 1–26% | 0,5 s |
| Groq `openai/gpt-oss-120b` | 157/183 (86%), KTC 80–90% – **chưa đo xong**, còn 17 câu (hết hạn mức ngày) | 13/18 (72%), KTC 49–88% | 1,5 s (gồm chờ giới hạn tốc độ) |

Lưu ý khi đưa vào báo cáo:
- Nhóm hỏi tiếp trên bộ 200 câu (ngữ cảnh không có câu bot) bị đo thấp hơn thực tế với cả ba model; dùng bộ `followup-ctx`.
- Trên `followup-ctx`, các câu "sai" còn lại phần lớn là model trả lời thẳng từ số liệu đã có trong câu bot trước thay vì gọi lại
  công cụ (nhãn bộ dữ liệu luôn đòi gọi công cụ). Trong chatbot, `LocalAgent` bỏ mọi văn bản tự do nên câu đó lùi về luồng luật.
- Bản 1 train trên dữ liệu chưa có câu bot trong ngữ cảnh; **bản 2** (train lại trên `data/` hiện tại, đã có câu bot và câu
  `sustained`) chưa chạy.
- **Đo lại bản 1 ngày 9/12** với `agent-spec.json` mới (công cụ có `sustained`, cách chấm thêm lỗi "tự bật duy trì"): 200 câu
  **179/200 (90%)**, KTC 84–93% (mô phỏng 12/16: cả 4 câu sai đều thiếu `hours=24` – 24 giờ cũng là mặc định của hệ thống, nhưng
  cách chấm đòi ghi rõ); bộ `sustained` **15/16 (94%)**, KTC 72–99% (bản 1 chưa học `sustained`, chỉ dựa mô tả tham số; 1 câu
  thiếu `sustained`). Không câu nào tự bật duy trì. Model có nhiệt độ thấp nhưng không tất định: nhóm hỏi tiếp 9/18 (lần 8/12:
  11/18). Kết quả cũ chuyển vào `chatbot-service/eval-results/v1-spec-cu/`.
- **Đổi cách chấm (9/12, người dùng đồng ý)**: model bỏ trống `hours` khi nhãn là 24 giờ được tính đúng, vì 24 giờ là mặc định
  của hệ thống (`SimulationProposer.DEFAULT_HOURS`) nên thẻ mô phỏng giống hệt. Bản 1 chấm lại: 200 câu **183/200 (92%)**, KTC
  87–95% (mô phỏng 16/16, hỏi tiếp 9/18); bộ `sustained` 15/16. Kết quả theo cách chấm cũ ở `eval-results/v1-cham-hours-cu/`.
  Các số Groq / Qwen gốc trong bảng trên vẫn theo cách chấm cũ; so sánh với bản 2 phải chấm lại cùng cách.
- Câu test là câu tổng hợp cùng nguồn với câu train (khác họ mẫu câu); chưa đo trên câu hỏi thật của người dùng
  (`agent-real-template.tsv`).

## Kết quả bản 2 (9/12/2026)

**Huấn luyện bản 2** (9/12/2026): dữ liệu `data/` hiện tại (có câu bot trong ngữ cảnh + câu `sustained`; train 946, val 114),
Colab T4, cùng notebook / tham số với bản 1 (2 epoch, 238 bước). Nạp vào Ollama tên `weathertwin-agent` (bản 1 giữ lại tên
`weathertwin-agent-v1`, file `weathertwin-agent-v1-Q4_K_M.gguf`, không commit). Chưa ghi loss / thời gian train của bản 2.

Đo cùng ngày, cùng cách chấm (sau khi tính `hours` bỏ trống = 24 giờ mặc định), cùng điều kiện như bản 1 (dữ liệu tổng hợp do AI
sinh, nhãn dự kiến chưa có người độc lập duyệt; người đo: tác giả; mỗi bộ đo một lần; KTC 95% Wilson):

| Bộ đo | Bản 1 | Bản 2 |
|---|---|---|
| 200 câu (`agent-synthetic-sample.tsv`) | 183/200 (92%), KTC 87–95% | 181/200 (91%), KTC 86–94% |
| 18 câu hỏi tiếp có câu bot (`followup-ctx`) | 13/18 (72%), KTC 49–88% | **16/18 (89%)**, KTC 67–97% |
| 16 câu duy trì (`sustained`, cụm chưa thấy khi train) | 15/16 (94%), KTC 72–99% | 14/16 (88%), KTC 64–97% |
| Trung vị độ trễ (bộ 200 câu, RTX 3050 4 GB) | – | 0,48 s |

Đọc kết quả: bản 2 tốt hơn ở câu hỏi tiếp khi ngữ cảnh có câu bot (đúng như chatbot thật), các bộ khác chênh 1–2 câu, nằm trong
khoảng tin cậy chồng nhau nên **không kết luận được bản nào hơn** ở các bộ đó. Nhóm hỏi tiếp của bộ 200 câu (ngữ cảnh không có
câu bot, khác chatbot thật) bản 2 8/18. Hai câu `sustained` bản 2 bỏ sót đều có cụm "liên tục" / "duy trì": `LocalAgent` vẫn bật
SUSTAINED theo từ khóa của luồng luật (`IntentFallbackParser.asksSustained`), nên trong chatbot hai câu này ra đúng; số đo trên là
của riêng model. Chatbot dùng bản 2 từ 9/12. Kết quả bản 1: `chatbot-service/eval-results/v1/`, bản 1 với model tên
`weathertwin-agent-v1` (bộ followup-ctx đo lại cùng ngày): `eval-results/agent-eval-weathertwin-agent-v1-*`.

## Giấy phép

Qwen2.5-3B-Instruct dùng **Qwen RESEARCH LICENSE AGREEMENT** (theo `ollama show qwen2.5:3b --modelfile`): dùng cho nghiên cứu,
không thương mại; phân phối lại phải giữ thông báo bản quyền của Alibaba Cloud. Phù hợp đồ án; nếu đưa sản phẩm ra thương mại phải
xem lại.
