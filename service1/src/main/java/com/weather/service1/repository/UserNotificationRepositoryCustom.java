package com.weather.service1.repository;

import com.weather.service1.model.NotificationType;
import com.weather.service1.model.UserNotification;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Truy vấn / ghi user_notifications của một người dùng. eventId nhận dạng chuỗi hex, lưu / lọc dưới dạng ObjectId; chuỗi không
 * phải ObjectId thì không khớp bản ghi nào. Bản ghi deleted = true không xuất hiện trong danh sách / đếm / đánh dấu.
 */
public interface UserNotificationRepositoryCustom {

    /**
     * Một lượt bulk upsert theo (userId, eventId): chưa có thì thêm (chưa đọc, chưa xóa), đã có thì giữ trạng thái đọc / xóa, chỉ
     * kéo dài expiresAt ($max). Trả các thông báo THÊM MỚI (để đẩy tới thiết bị đúng một lần).
     */
    List<UserNotification> upsertAll(Collection<UserNotification> notifications);

    /** Trang thông báo (chưa xóa) của người dùng, mới nhất trước (eventCreatedAt rồi _id giảm dần); type null = mọi loại. */
    List<UserNotification> findPage(String userId, boolean unreadOnly, NotificationType type, long skip, int limit);

    /** Số thông báo (chưa xóa) khớp bộ lọc như {@link #findPage}. */
    long count(String userId, boolean unreadOnly, NotificationType type);

    /** Thông báo (chưa xóa) của người dùng theo eventId. */
    Optional<UserNotification> findActive(String userId, String eventId);

    /** Đánh dấu đã đọc (readAt = lần đọc đầu tiên); trả bản ghi sau khi ghi, không có / đã xóa -> empty. */
    Optional<UserNotification> markRead(String userId, String eventId, Instant readAt);

    /** Đánh dấu mọi thông báo chưa đọc (chưa xóa) là đã đọc; trả số bản ghi đổi. */
    long markAllRead(String userId, Instant readAt);

    /** Ẩn khỏi danh sách (deleted = true); false khi không có / đã xóa. */
    boolean softDelete(String userId, String eventId);

    /** eventId (chuỗi hex) đã có bản ghi của người dùng trong {@code eventIds}, kể cả bản ghi đã xóa. */
    Set<String> findExistingEventIds(String userId, Collection<String> eventIds);
}
