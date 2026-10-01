package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.response.UnitDetailResponse;
import com.weather.service1.model.GeoJsonResource;
import com.weather.service1.service.BoundaryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.Locale;

/**
 * Ranh giới hành chính dạng GeoJSON thô (cho thư viện bản đồ) và chi tiết đơn vị (ApiResponse).
 */
@RestController
@RequestMapping(ApiPaths.MAP_BOUNDARIES)
@RequiredArgsConstructor
public class BoundaryController {

    static final MediaType GEO_JSON = MediaType.parseMediaType("application/geo+json");

    private final BoundaryService boundaryService;
    private final AppProperties props;

    /** 34 tỉnh/thành (đơn giản hóa ~5%, giữ hải đảo). */
    @GetMapping("/provinces")
    public ResponseEntity<byte[]> provinces(@RequestHeader(value = HttpHeaders.ACCEPT_ENCODING, required = false) String acceptEncoding,
                                            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        return serve(boundaryService.provinces(), acceptEncoding, ifNoneMatch);
    }

    /** Xã/phường/đặc khu của một tỉnh (đơn giản hóa 10%). */
    @GetMapping("/provinces/{code}/communes")
    public ResponseEntity<byte[]> communes(@PathVariable String code,
                                           @RequestHeader(value = HttpHeaders.ACCEPT_ENCODING, required = false) String acceptEncoding,
                                           @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        return serve(boundaryService.communes(code), acceptEncoding, ifNoneMatch);
    }

    /** Chi tiết đơn vị (tỉnh: 2 chữ số, xã: 5 chữ số), không kèm hình học. */
    @GetMapping("/{code}")
    public ApiResponse<UnitDetailResponse> detail(@PathVariable String code) {
        return ApiResponse.ok(boundaryService.detail(code));
    }

    private ResponseEntity<byte[]> serve(GeoJsonResource resource, String acceptEncoding, String ifNoneMatch) {
        boolean gzip = acceptsGzip(acceptEncoding);
        String etag = gzip ? resource.etagGzip() : resource.etagIdentity();
        CacheControl cache = CacheControl.maxAge(props.getMap().getBoundaryMaxAge()).cachePublic();
        if (matches(ifNoneMatch, resource)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(cache)
                    .header(HttpHeaders.VARY, HttpHeaders.ACCEPT_ENCODING).build();
        }
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(GEO_JSON)
                .eTag(etag)
                .cacheControl(cache)
                .header(HttpHeaders.VARY, HttpHeaders.ACCEPT_ENCODING);
        if (gzip) {
            return builder.header(HttpHeaders.CONTENT_ENCODING, "gzip").body(resource.gzip());
        }
        return builder.body(resource.decompress());
    }

    static boolean acceptsGzip(String acceptEncoding) {
        if (acceptEncoding == null) {
            return false;
        }
        return Arrays.stream(acceptEncoding.toLowerCase(Locale.ROOT).split(","))
                .map(String::trim)
                .anyMatch(e -> (e.equals("gzip") || e.startsWith("gzip;")) && !e.replace(" ", "").matches("gzip;q=0(\\.0*)?"));
    }

    /** If-None-Match khớp ETag bản gzip hoặc bản giải nén (bỏ tiền tố W/). */
    private static boolean matches(String ifNoneMatch, GeoJsonResource resource) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
            return false;
        }
        for (String tag : ifNoneMatch.split(",")) {
            String t = tag.trim();
            if (t.startsWith("W/")) {
                t = t.substring(2);
            }
            if (t.equals("*") || t.equals(resource.etagGzip()) || t.equals(resource.etagIdentity())) {
                return true;
            }
        }
        return false;
    }
}
