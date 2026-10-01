package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.constant.MapThemes;
import com.weather.service1.dto.response.MapConfigResponse;
import com.weather.service1.service.MapConfigService;
import com.weather.service1.service.StyleService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cấu hình bản đồ và style basemap (JSON thô cho MapLibre).
 */
@RestController
@RequestMapping(ApiPaths.MAP)
@RequiredArgsConstructor
public class MapController {

    private final MapConfigService configService;
    private final StyleService styleService;
    private final AppProperties props;

    @GetMapping("/config")
    public ApiResponse<MapConfigResponse> config() {
        return ApiResponse.ok(configService.config());
    }

    @GetMapping(value = ApiPaths.MAP_STYLE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> style(@RequestParam(name = MapThemes.PARAM, required = false) String theme) {
        String body = styleService.style(theme);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.maxAge(props.getMap().getBasemap().getStyleMaxAge()).cachePublic())
                .body(body);
    }
}
