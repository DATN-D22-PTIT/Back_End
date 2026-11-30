package com.weather.chatbot.model;

import lombok.Data;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.util.List;

/** Phần cần dùng của tỉnh / thành trong weather_db.administrative_boundaries (chỉ đọc, không lấy hình học). */
@Data
@Document(collection = "administrative_boundaries")
public class AdministrativeProvince {

    @MongoId(FieldType.STRING)
    private String id;

    private String name;

    /** Tên các tỉnh cũ đã sáp nhập vào tỉnh này. */
    private List<String> mergedFrom;
}
