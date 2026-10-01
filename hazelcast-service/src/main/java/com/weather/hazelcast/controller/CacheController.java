package com.weather.hazelcast.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.commons.i18n.Messages;
import com.weather.hazelcast.dto.response.CacheClearResponse;
import com.weather.hazelcast.dto.response.CacheHealthResponse;
import com.weather.hazelcast.dto.response.MapStatsResponse;
import com.weather.hazelcast.security.AdminGuard;
import com.weather.hazelcast.service.CacheAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * API giám sát / quản trị cache. Gateway định tuyến /api/v1/cache/** tới service này.
 */
@RestController
@RequestMapping("/api/v1/cache")
@RequiredArgsConstructor
public class CacheController {

    private final CacheAdminService cacheAdminService;
    private final Messages messages;

    /** Trạng thái cụm (public). Trả 503 nếu member không chạy. */
    @GetMapping("/health")
    public ResponseEntity<ApiResponse<CacheHealthResponse>> health() {
        CacheHealthResponse health = cacheAdminService.health();
        HttpStatus status = "UP".equals(health.status()) ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).body(ApiResponse.ok(health));
    }

    /** Thống kê các map (ADMIN). */
    @GetMapping("/maps")
    public ApiResponse<List<MapStatsResponse>> listMaps(
            @RequestHeader(value = AdminGuard.HEADER_USER_ROLES, required = false) String roles) {
        AdminGuard.requireAdmin(roles);
        return ApiResponse.ok(cacheAdminService.listMaps());
    }

    /** Xóa toàn bộ dữ liệu một map (ADMIN). */
    @DeleteMapping("/maps/{name}")
    public ApiResponse<CacheClearResponse> clearMap(
            @PathVariable String name,
            @RequestHeader(value = AdminGuard.HEADER_USER_ROLES, required = false) String roles) {
        AdminGuard.requireAdmin(roles);
        return ApiResponse.ok("cache.map.cleared", messages.get("cache.map.cleared", name), cacheAdminService.clearMap(name));
    }

    /** Xóa một key khỏi map (ADMIN). */
    @DeleteMapping("/maps/{name}/{key}")
    public ApiResponse<CacheClearResponse> evictKey(
            @PathVariable String name,
            @PathVariable String key,
            @RequestHeader(value = AdminGuard.HEADER_USER_ROLES, required = false) String roles) {
        AdminGuard.requireAdmin(roles);
        return ApiResponse.ok("cache.key.evicted", messages.get("cache.key.evicted", name), cacheAdminService.evictKey(name, key));
    }
}
