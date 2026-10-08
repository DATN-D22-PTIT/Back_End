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
 * Lưu lượng sông theo ngày của một trạm (collection river_discharge, _id = mã trạm): job lũ hằng ngày ghi đè cả bản ghi
 * (app.flood.past-days ngày qua + app.flood.forecast-days ngày tới). Tự xóa khi issuedAt quá 7 ngày (TTL).
 * <p>Index: ix_river_discharge_province (provinceCode), ttl_river_discharge_issued (issuedAt).
 */
@Document(collection = MongoCollections.RIVER_DISCHARGE)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RiverDischarge {

    @MongoId(FieldType.STRING)
    private String id;

    private String provinceCode;

    private Instant issuedAt;

    private List<Day> daily;

    /**
     * Một ngày (yyyy-MM-dd giờ địa phương), m³/s: discharge = river_discharge của GloFAS; dischargeMax / dischargeMin = lớn
     * nhất / nhỏ nhất của các thành viên dự báo tổ hợp (thường chỉ có với ngày dự báo).
     */
    public record Day(String date, Double discharge, Double dischargeMax, Double dischargeMin) {
    }
}
