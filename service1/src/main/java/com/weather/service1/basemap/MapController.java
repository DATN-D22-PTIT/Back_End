package com.weather.service1.basemap;

import com.weather.commons.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * Cấu hình bản đồ và style basemap (JSON thô cho MapLibre).
 */
@RestController
@RequestMapping("/api/v1/map")
@RequiredArgsConstructor
public class MapController {

    private final MapConfigService configService;
    private final StyleService styleService;

    @GetMapping("/config")
    public ApiResponse<MapConfigService.MapConfig> config() {
        return ApiResponse.ok(configService.config());
    }

    @GetMapping(value = "/style.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> style(@RequestParam(required = false) String theme) {
        String body = styleService.style(theme);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                .body(body);
    }
}
