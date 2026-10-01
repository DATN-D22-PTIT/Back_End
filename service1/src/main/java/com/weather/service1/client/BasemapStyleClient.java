package com.weather.service1.client;

import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.MapThemes;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Tải style basemap (JSON thô, chưa vá) từ OpenFreeMap: theme dark lấy app.map.basemap.dark-style-url, còn lại
 * light-style-url. Timeout theo app.map.basemap.fetch-timeout / connect-timeout (RestClient "basemapRestClient").
 */
@Component
public class BasemapStyleClient {

    private final RestClient http;
    private final AppProperties.Basemap props;

    public BasemapStyleClient(@Qualifier("basemapRestClient") RestClient http, AppProperties props) {
        this.http = http;
        this.props = props.getMap().getBasemap();
    }

    /** URL style upstream của theme (đã chuẩn hóa: light | dark). */
    public String styleUrl(String theme) {
        return MapThemes.DARK.equals(theme) ? props.getDarkStyleUrl() : props.getLightStyleUrl();
    }

    /** JSON style thô của theme; lỗi kết nối / HTTP được ném ra để phía gọi lui về bản tốt gần nhất / bản dự phòng. */
    public String fetchStyle(String theme) {
        return http.get().uri(styleUrl(theme)).accept(MediaType.APPLICATION_JSON).retrieve().body(String.class);
    }
}
