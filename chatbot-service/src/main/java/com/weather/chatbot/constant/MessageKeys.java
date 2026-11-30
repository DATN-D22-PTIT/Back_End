package com.weather.chatbot.constant;

/** Khóa i18n trong messages.properties / messages_en.properties. */
public final class MessageKeys {

    public static final String UNAUTHORIZED = "error.unauthorized";
    public static final String FORBIDDEN = "error.forbidden";
    public static final String CONVERSATION_NOT_FOUND = "chat.conversation.notFound";
    public static final String MESSAGE_NOT_FOUND = "chat.message.notFound";
    public static final String ACTION_NOT_PENDING = "chat.action.notPending";
    public static final String ACTION_FORBIDDEN = "chat.action.forbidden";
    public static final String OLLAMA_UNAVAILABLE = "chat.ollama.unavailable";

    private MessageKeys() {
    }
}
