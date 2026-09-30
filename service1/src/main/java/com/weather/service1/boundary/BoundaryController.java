package com.weather.service1.boundary;

import com.weather.commons.dto.ApiResponse;
import com.weather.commons.exception.AppException;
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

import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;

/**
 * Ranh giới hành chính dạng GeoJSON thô (cho thư viện bản đồ) và chi tiết đơn vị (ApiResponse).
 */
@RestController
@RequestMapping("/api/v1/map/boundaries")
@RequiredArgsConstructor
public class BoundaryController {

    static final MediaType GEO_JSON = MediaType.parseMediaType("application/geo+json");

    private final GeoResourceStore store;
    private final BoundaryService boundaryService;

    /** 34 tỉnh/thành (đơn giản hóa ~5%, giữ hải đảo). */
    @GetMapping("/provinces")
    public ResponseEntity<byte[]> provinces(@RequestHeader(value = HttpHeaders.ACCEPT_ENCODING, required = false) String acceptEncoding,
                                            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        return serve(store.provinces(), acceptEncoding, ifNoneMatch);
    }

    /** Xã/phường/đặc khu của một tỉnh (đơn giản hóa 10%). */
    @GetMapping("/provinces/{code}/communes")
    public ResponseEntity<byte[]> communes(@PathVariable String code,
                                           @RequestHeader(value = HttpHeaders.ACCEPT_ENCODING, required = false) String acceptEncoding,
                                           @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        GeoResourceStore.GzResource resource = store.communes(code)
                .orElseThrow(() -> AppException.notFound("Không tìm thấy tỉnh/thành phố " + code));
        return serve(resource, acceptEncoding, ifNoneMatch);
    }

    /** Chi tiết đơn vị (tỉnh: 2 chữ số, xã: 5 chữ số), không kèm hình học. */
    @GetMapping("/{code}")
    public ApiResponse<BoundaryService.UnitDetail> detail(@PathVariable String code) {
        return ApiResponse.ok(boundaryService.detail(code));
    }

    private static ResponseEntity<byte[]> serve(GeoResourceStore.GzResource resource, String acceptEncoding, String ifNoneMatch) {
        boolean gzip = acceptsGzip(acceptEncoding);
        String etag = gzip ? resource.etagGzip() : resource.etagIdentity();
        CacheControl cache = CacheControl.maxAge(Duration.ofDays(1)).cachePublic();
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
    private static boolean matches(String ifNoneMatch, GeoResourceStore.GzResource resource) {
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
