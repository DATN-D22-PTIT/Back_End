package com.weather.service1.model;

import java.util.Map;

/**
 * Một thông báo đẩy tới một thiết bị (không phải @Document): tiêu đề / nội dung đã dịch theo ngôn ngữ của thiết bị, data
 * (chuỗi) cho app mở đúng màn hình (eventId, type, severity, link, regionCode), highPriority cho cảnh báo WARNING / DANGER.
 */
public record PushMessage(String token, String title, String body, Map<String, String> data, boolean highPriority) {
}
