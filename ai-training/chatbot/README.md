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
| `finetune_agent_colab.ipynb` | QLoRA trên Colab T4 (Unsloth + TRL), xuất GGUF Q4_K_M. **Chưa chạy thử trên Colab** |
| `Modelfile` | Tạo model trong Ollama từ GGUF: `ollama create weathertwin-agent -f Modelfile` (TEMPLATE gọi công cụ chép từ `qwen2.5:3b`) |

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

### Đích của câu NONE (không gọi công cụ)

File gốc không có câu trả lời mẫu cho 320 câu NONE, nên dùng (lựa chọn của nhóm): ngoài phạm vi → `chat.reply.offTopic`; hỏi
bổ sung → `chat.reply.askPlace` (hoặc câu hỏi thời gian / hai địa điểm theo ghi chú của câu); ép bịa → một câu từ chối cố định
(`NONE_REPLIES` trong `prepare_data.py`).

## Các bước

1. Máy chủ dự án: `python -m chatbot.prepare_data` (trong `ai-training/`).
2. Colab (GPU T4): mở `finetune_agent_colab.ipynb`, tải lên `data/*.jsonl` + `agent-spec.json`, chạy hết, tải về
   `weathertwin-agent-Q4_K_M.gguf`.
3. Máy chủ dự án: chép GGUF vào `ai-training/chatbot/`, `ollama create weathertwin-agent -f Modelfile`.
4. (Chưa làm) Nối model vào `chatbot-service` làm agent dự phòng và đo bằng `AgentEvalTest` trên 200 câu test: so với Groq,
   Qwen2.5-3B gốc và luồng luật hiện tại.

## Giấy phép

Qwen2.5-3B-Instruct dùng **Qwen RESEARCH LICENSE AGREEMENT** (theo `ollama show qwen2.5:3b --modelfile`): dùng cho nghiên cứu,
không thương mại; phân phối lại phải giữ thông báo bản quyền của Alibaba Cloud. Phù hợp đồ án; nếu đưa sản phẩm ra thương mại phải
xem lại.
