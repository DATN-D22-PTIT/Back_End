package com.weather.service2.model;

import com.weather.service2.constant.MongoCollections;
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
 * Tùy chọn người dùng, collection user_preferences. _id = userId.
 * service2 chỉ đọc {@code defaultRegionCode} cho UC2.1 (đổi mặc định thuộc M6.4).
 */
@Document(collection = MongoCollections.USER_PREFERENCES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserPreference {

    @MongoId(FieldType.STRING)
    private String id;

    private String defaultRegionCode;

    private String tempUnit;

    private String windUnit;

    private String language;

    private String themeMode;

    private List<String> watchedRegionCodes;

    private Instant updatedAt;
}
