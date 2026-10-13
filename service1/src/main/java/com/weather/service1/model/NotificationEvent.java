package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/**
 * Một sự kiện thông báo dùng chung cho nhiều người (collection notification_events), vd. một cảnh báo của một tỉnh trong một ngày.
 * dedupeKey (unique) chống trùng khi job sinh lại: "ADVISORY:&lt;type&gt;:&lt;mã tỉnh&gt;:&lt;ngày bắt đầu&gt;:&lt;level&gt;",
 * "RAIN:&lt;mã tỉnh&gt;:&lt;ngày&gt;:&lt;HH:mm-HH:mm&gt;", "DAILY:&lt;mã tỉnh&gt;:&lt;ngày&gt;", "SYSTEM:&lt;uuid&gt;".
 * title / content lưu bản ngôn ngữ mặc định (tiếng Việt); có messageKey thì API dịch lại theo Accept-Language bằng khóa
 * {@code <messageKey>.title} / {@code <messageKey>.content} với đối số params (phần tử là giá trị hoặc khóa lồng
 * {@code { key, args }}, xem component/NotificationTexts). Thông báo hệ thống không có messageKey: trả nguyên văn.
 * <p>Index (config/MongoIndexInitializer): ux_events_dedupe (unique, partial dedupeKey kiểu chuỗi), ix_events_type_time,
 * ix_events_region_time, ttl_events_expires (theo expiresAt).
 */
@Document(collection = MongoCollections.NOTIFICATION_EVENTS)
@Getter
@Setter
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class NotificationEvent {

    /** ObjectId do MongoDB sinh. */
    @Id
    private String id;

    private NotificationType type;

    /** INFO | WARNING | DANGER (cùng thang với level của cảnh báo). */
    private AdvisoryLevel severity;

    private String title;

    private String content;

    private String messageKey;

    private List<Object> params;

    private String regionCode;

    private NotificationAudience audience;

    /** Đường dẫn FE (vd. /forecast?region=01). */
    private String link;

    private String dedupeKey;

    /** userId của quản trị viên gửi (thông báo hệ thống); null với thông báo do hệ thống sinh. */
    private String createdBy;

    private Instant createdAt;

    private Instant expiresAt;
}
