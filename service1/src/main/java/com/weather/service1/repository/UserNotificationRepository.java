package com.weather.service1.repository;

import com.weather.service1.model.UserNotification;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Truy cập user_notifications (unique userId + eventId). Mọi truy vấn theo eventId (lưu ObjectId) và mọi lượt ghi nằm ở
 * {@link UserNotificationRepositoryCustom}.
 */
public interface UserNotificationRepository extends MongoRepository<UserNotification, String>, UserNotificationRepositoryCustom {
}
