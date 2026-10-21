package com.weather.simulation.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.constant.ApiPaths;
import com.weather.simulation.constant.DataConstants;
import com.weather.simulation.dto.request.ExportRequest;
import com.weather.simulation.dto.response.ExportJobResponse;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.service.ExportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

/** Xuất dữ liệu ra Excel (UC5.3; RESEARCHER / ADMIN). */
@RestController
@RequestMapping(ApiPaths.EXPORTS)
@RequiredArgsConstructor
public class ExportController {

    private final ExportService exportService;

    /** Tạo yêu cầu xuất: 202 + job PENDING (file sinh nền); tiêu đề cột theo Accept-Language. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<ExportJobResponse> create(@AuthenticationPrincipal JwtUserPrincipal user,
                                                 @Valid @RequestBody ExportRequest request, Locale locale) {
        return ApiResponse.ok(exportService.create(user, request, locale));
    }

    @GetMapping
    public ApiResponse<PageResponse<ExportJobResponse>> list(@AuthenticationPrincipal JwtUserPrincipal user,
                                                             @RequestParam(required = false) Integer page,
                                                             @RequestParam(required = false) Integer size,
                                                             @RequestParam(defaultValue = "false") boolean all) {
        return ApiResponse.ok(exportService.list(user, all, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<ExportJobResponse> get(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String id) {
        return ApiResponse.ok(exportService.get(user, id));
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> download(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String id) {
        ExportService.ExportFile file = exportService.download(user, id);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(file.fileName())
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(DataConstants.XLSX_CONTENT_TYPE))
                .contentLength(file.size())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(new FileSystemResource(file.path()));
    }
}
