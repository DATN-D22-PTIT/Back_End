package com.weather.simulation.model;

import com.weather.simulation.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Vùng khí hậu (collection meteorological_zones, UC3.2): _id = mã vùng (B1..B4, N1..N3), regionCodes = mã các tỉnh thuộc
 * vùng (theo tỉnh lỵ). geometry để null: FE tô màu các tỉnh thành viên.
 */
@Document(collection = MongoCollections.METEOROLOGICAL_ZONES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MeteorologicalZone {

    @MongoId(FieldType.STRING)
    private String id;

    private String name;

    private String description;

    @Field(write = Field.Write.ALWAYS)
    private Map<String, Object> geometry;

    private List<String> regionCodes;

    private Instant updatedAt;
}
