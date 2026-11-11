package com.weather.service1.repository;

import com.weather.service1.model.DevicePlatform;
import com.weather.service1.model.UserDevice;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** Truy vấn user_devices bằng MongoTemplate. */
public interface UserDeviceRepositoryCustom {

    /**
     * Đăng ký / làm mới thiết bị theo token (upsert): gán userId (token của người khác chuyển sang người này), platform, locale,
     * appVersion, lastSeenAt = now; createdAt chỉ ghi lần đầu. Trả bản ghi sau khi ghi.
     */
    UserDevice register(String token, String userId, DevicePlatform platform, String locale, String appVersion, Instant now);

    /** Giữ {@code keep} thiết bị dùng gần nhất của người dùng, xóa phần còn lại; trả số đã xóa. */
    long trimToLatest(String userId, int keep);

    /** Xóa thiết bị {@code token} của người dùng (token của người khác không bị đụng); trả true nếu có xóa. */
    boolean delete(String userId, String token);

    List<UserDevice> findByUserIds(Collection<String> userIds);

    /** Xóa các token FCM báo không còn hợp lệ (gỡ app, token hết hạn, khác dự án). */
    long deleteTokens(Collection<String> tokens);
}
