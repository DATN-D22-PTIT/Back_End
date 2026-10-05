package com.weather.service1.service;

import com.weather.service1.dto.response.ReverseGeocodeResponse;

/**
 * Reverse geocode: tọa độ -> tỉnh / xã theo dữ liệu của hệ thống (tên hiển thị luôn lấy từ DB/danh mục của mình),
 * địa chỉ cấp đường/POI từ Nominatim (bỏ qua trong vùng đặc khu hoặc ngoài Việt Nam), kèm thời tiết hiện tại.
 * Kết quả địa lý được cache theo tọa độ làm tròn 4 chữ số (Hazelcast "geocode-reverse").
 */
public interface ReverseGeocodeService {

    /**
     * Reverse geocode tại (lat, lon); tọa độ không hợp lệ -> 400 geo.coords.invalid, PIP lỗi -> 503 geo.reverse.unavailable.
     * Điểm không thuộc xã nào (biển ven bờ, vịnh) được gán cho xã gần nhất trong app.geo.coastal-max-meters chỉ khi điểm gần
     * xã đó hơn đất liền nước láng giềng (Campuchia, Thái Lan, Trung Quốc đại lục + Hải Nam; nguyên tắc đường cách đều) và
     * Nominatim không báo nước khác; ngược lại trả "ngoài Việt Nam". Vùng Hoàng Sa / Trường Sa luôn thuộc đặc khu tương ứng.
     */
    ReverseGeocodeResponse reverse(Double lat, Double lon);
}
