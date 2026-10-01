package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;

/**
 * Địa danh (collection landmarks), seed từ classpath:geo/landmarks.json, ghi đè cả bản ghi mỗi lần khởi động.
 * Các trường tùy chọn luôn được ghi (kể cả null) để document giữ đủ khóa.
 * <p>Index (config/MongoIndexInitializer): geo_landmarks_location (2dsphere), ix_landmarks_search.
 */
@Document(collection = MongoCollections.LANDMARKS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Landmark {

    @MongoId(FieldType.STRING)
    private String id;

    private String name;

    private String searchName;

    private String category;

    @Field(write = Field.Write.ALWAYS)
    private String description;

    private GeoJsonPoint location;

    @Field(write = Field.Write.ALWAYS)
    private String provinceCode;

    @Field(write = Field.Write.ALWAYS)
    private String provinceName;

    @Field(write = Field.Write.ALWAYS)
    private String communeCode;

    /** Nguồn tọa độ (nominatim, manual...). */
    @Field(write = Field.Write.ALWAYS)
    private String coordSource;

    private String source;

    private Instant updatedAt;
}
