package com.weather.service1.service;

/**
 * Style basemap OpenFreeMap đã vá (xem {@link com.weather.service1.component.StylePatcher}). Cache 24h (Hazelcast map
 * "boundaries", khóa "style:v&lt;phiên bản vá&gt;:&lt;theme&gt;", kèm bản trong bộ nhớ). Upstream lỗi: trả bản tốt gần nhất, không có thì trả
 * style dự phòng đóng gói (classpath:basemap/).
 */
public interface StyleService {

    /** JSON style đã vá cho theme: rỗng / "light" -> light, "dark" -> dark, giá trị khác -> 400 map.theme.invalid. */
    String style(String theme);
}
