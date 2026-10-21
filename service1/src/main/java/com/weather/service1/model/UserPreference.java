package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;
import java.util.List;

/**
 * Tùy chọn của người dùng (collection user_preferences, _id = userId dạng chuỗi hex của weather_auth_db.users._id).
 * service1 ghi bằng $set: watchedRegionCodes (địa điểm yêu thích), commuteWindows, notifications (phần chung của cài đặt thông
 * báo), defaultRegionCode (vị trí mặc định, lưu cùng cài đặt thông báo hoặc qua /api/v1/preferences), tempUnit / windUnit /
 * language / themeMode (tùy chọn cá nhân UC6.4) và updatedAt.
 */
@Document(collection = MongoCollections.USER_PREFERENCES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserPreference {

    /** userId, luôn lưu dạng chuỗi (không đổi sang ObjectId). */
    @MongoId(FieldType.STRING)
    private String id;

    /** Vị trí mặc định (mã tỉnh) người dùng chọn; null = chưa chọn (khi đó thông báo dùng vị trí gần nhất / tỉnh yêu thích đầu). */
    private String defaultRegionCode;

    /** C | F. */
    private String tempUnit;

    /** kmh | ms. */
    private String windUnit;

    /** vi | en. */
    private String language;

    /** auto | light | dark. */
    private String themeMode;

    /** Mã tỉnh yêu thích theo thứ tự người dùng chọn. */
    private List<String> watchedRegionCodes;

    /** Khung giờ đi làm / tan làm (1 tới app.advisory.commute.max-windows khung); chưa có thì dùng khung mặc định. */
    private List<CommuteWindow> commuteWindows;

    /** Phần chung của cài đặt thông báo (chưa lưu -> mặc định app.notification.defaults). */
    private NotificationPreference notifications;

    private Instant updatedAt;
}
