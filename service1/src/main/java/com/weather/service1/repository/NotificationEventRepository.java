package com.weather.service1.repository;

import com.weather.service1.model.NotificationAudience;
import com.weather.service1.model.NotificationEvent;
import com.weather.service1.model.NotificationType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** Truy cập notification_events. Ghi theo dedupeKey qua {@link NotificationEventRepositoryCustom}; thông báo hệ thống ghi bằng insert. */
public interface NotificationEventRepository extends MongoRepository<NotificationEvent, String>, NotificationEventRepositoryCustom {

    /** Sự kiện đã có trong các dedupeKey (chỉ đọc dedupeKey). */
    @Query(value = "{ 'dedupeKey': { '$in': ?0 } }", fields = "{ 'dedupeKey': 1 }")
    List<NotificationEvent> findKeysByDedupeKeyIn(Collection<String> dedupeKeys);

    /**
     * Sự kiện theo loại + đối tượng tạo từ {@code since} và chưa hết hạn ở {@code now} (thông báo hệ thống cho mọi người dùng; chỉ
     * đọc trường cần để tạo user_notifications).
     */
    @Query(value = "{ 'type': ?0, 'audience': ?1, 'createdAt': { '$gte': ?2 }, 'expiresAt': { '$gt': ?3 } }",
            fields = "{ 'type': 1, 'severity': 1, 'createdAt': 1, 'expiresAt': 1 }")
    List<NotificationEvent> findActiveSince(NotificationType type, NotificationAudience audience, Instant since, Instant now);

    /** Phân trang sự kiện theo loại + đối tượng (danh sách thông báo hệ thống đã gửi). */
    Page<NotificationEvent> findByTypeAndAudience(NotificationType type, NotificationAudience audience, Pageable pageable);
}
