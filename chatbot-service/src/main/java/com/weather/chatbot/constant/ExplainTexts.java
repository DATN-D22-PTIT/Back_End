package com.weather.chatbot.constant;

/** Câu hỏi và ghi chú gửi cho LLM khi giải thích kết quả một phiên mô phỏng. */
public final class ExplainTexts {

    public static final String QUESTION = "Hãy cho tôi biết kết quả mô phỏng vừa chạy.";
    public static final String HINT = "Đây là kết quả mô phỏng what-if, không phải dự báo. Tóm tắt người dùng đã "
            + "thay đổi gì, kết quả chênh so với dự báo gốc ra sao và thay đổi theo thời gian thế nào, nêu mốc chênh lớn "
            + "nhất. Không giải thích cơ chế vật lý ngoài bảng. Có thể dùng 4-6 câu.";

    private ExplainTexts() {
    }
}
