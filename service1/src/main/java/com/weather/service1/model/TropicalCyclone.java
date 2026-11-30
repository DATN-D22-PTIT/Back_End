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
import java.util.Map;

/**
 * Một cơn bão / áp thấp nhiệt đới (collection tropical_cyclones, _id = eventid của GDACS) có đường đi cắt hộp
 * app.storm.box, còn hoạt động hoặc kết thúc chưa quá app.storm.recent-days. Job bão 30 phút ghi đè cả bản ghi; tự xóa khi
 * updatedAt quá 60 ngày (TTL). Gió km/h (gió duy trì của GDACS), thời gian UTC.
 * <p>Index: ttl_storm_updated (updatedAt; phục vụ cả sắp xếp mới nhất trước).
 */
@Document(collection = MongoCollections.TROPICAL_CYCLONES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TropicalCyclone {

    @MongoId(FieldType.STRING)
    private String id;

    /** Lượt cập nhật (episode) của GDACS đã dùng. */
    private Integer episodeId;

    /** Tên bão (eventname của GDACS, bỏ hậu tố năm "-26"). */
    private String name;

    /** GREEN | ORANGE | RED (mức cảnh báo tổng thể của GDACS). */
    private String alertLevel;

    /** GDACS còn theo dõi (iscurrent). */
    private boolean active;

    /** Cấp theo {@link #maxWindKmh}. */
    private StormCategory category;

    /** Gió duy trì lớn nhất đã đạt (các điểm quá khứ + hiện tại, không tính dự báo). */
    private Double maxWindKmh;

    private boolean affectsVietnam;

    /** Khoảng cách nhỏ nhất (km) từ vị trí hiện tại + dự báo (bão đã tan: cả đường đi) tới đất liền VN, Hoàng Sa, Trường Sa. */
    private Double nearestDistanceKm;

    private Instant startedAt;

    /** Thời điểm của vị trí mới nhất (todate của GDACS). */
    private Instant updatedAt;

    /** Lúc job lấy dữ liệu. */
    private Instant fetchedAt;

    private TrackPoint position;

    /** Đường đi theo thời gian: quá khứ, hiện tại, dự báo (forecast = true). */
    private List<TrackPoint> track;

    /** Vùng nón dự báo (GeoJSON Polygon / MultiPolygon của GDACS), null khi không có. */
    private Map<String, Object> cone;

    /**
     * Một điểm đường đi. distanceKm (tới đất liền VN / Hoàng Sa / Trường Sa), inEastSea (nằm trong vùng Biển Đông
     * app.storm.east-sea) và regionCodes (tỉnh ven biển cách điểm không quá app.storm.region-km) tính lúc job chạy, dùng cho
     * cảnh báo STORM; không trả qua API.
     */
    public record TrackPoint(Instant time, double lat, double lon, Double windKmh, StormCategory category, boolean forecast,
                             Double distanceKm, boolean inEastSea, List<String> regionCodes) {
    }
}
