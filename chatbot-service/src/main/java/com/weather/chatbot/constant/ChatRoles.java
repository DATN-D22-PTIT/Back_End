package com.weather.chatbot.constant;

/** Vai trò tin nhắn và trạng thái thao tác mô phỏng chờ xác nhận. */
public final class ChatRoles {

    public static final String USER = "USER";
    public static final String ASSISTANT = "ASSISTANT";

    public static final String ACTION_PENDING = "PENDING";
    public static final String ACTION_CONFIRMED = "CONFIRMED";
    public static final String ACTION_CANCELLED = "CANCELLED";
    public static final String ACTION_FAILED = "FAILED";

    private ChatRoles() {
    }
}
