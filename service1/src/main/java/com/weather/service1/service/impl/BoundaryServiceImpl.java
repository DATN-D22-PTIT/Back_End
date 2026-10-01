package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.dto.response.UnitDetailResponse;
import com.weather.service1.mapper.AdministrativeBoundaryMapper;
import com.weather.service1.model.AdministrativeBoundary;
import com.weather.service1.model.GeoJsonResource;
import com.weather.service1.repository.AdministrativeBoundaryRepository;
import com.weather.service1.repository.GeoResourceRepository;
import com.weather.service1.service.BoundaryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

/**
 * Chi tiết một đơn vị hành chính (không kèm hình học đầy đủ), đọc từ administrative_boundaries,
 * thiếu trường nào thì bổ sung từ danh mục tĩnh ({@link AdministrativeBoundaryMapper}). GeoJSON ranh giới lấy từ
 * {@link GeoResourceRepository}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BoundaryServiceImpl implements BoundaryService {

    private static final Pattern CODE = Pattern.compile("^[0-9]{2}([0-9]{3})?$");

    private final AdministrativeBoundaryRepository boundaryRepository;
    private final UnitCatalog catalog;
    private final GeoResourceRepository geoResourceRepository;
    private final AdministrativeBoundaryMapper boundaryMapper;

    @Override
    public GeoJsonResource provinces() {
        return geoResourceRepository.provinces();
    }

    @Override
    public GeoJsonResource communes(String provinceCode) {
        return geoResourceRepository.communes(provinceCode)
                .orElseThrow(() -> AppException.notFound("boundary.province.notFound", provinceCode));
    }

    @Override
    public UnitDetailResponse detail(String code) {
        if (code == null || !CODE.matcher(code).matches()) {
            throw AppException.notFound("boundary.unit.notFound", String.valueOf(code));
        }
        AdministrativeBoundary found = null;
        try {
            found = boundaryRepository.findDetailById(code).orElse(null);
        } catch (RuntimeException e) {
            log.warn("Không đọc được administrative_boundaries {}: {}", code, e.getMessage());
        }
        boolean province = code.length() == 2;
        if (province) {
            UnitCatalog.ProvinceInfo p = catalog.province(code).orElse(null);
            if (found == null && p == null) {
                throw AppException.notFound("boundary.province.notFound", code);
            }
            return boundaryMapper.toProvinceDetail(code, found, p);
        }
        UnitCatalog.CommuneInfo c = catalog.commune(code).orElse(null);
        if (found == null && c == null) {
            throw AppException.notFound("boundary.commune.notFound", code);
        }
        UnitCatalog.ProvinceInfo parent = catalog.province(boundaryMapper.parentCode(found, c)).orElse(null);
        return boundaryMapper.toCommuneDetail(code, found, c, parent);
    }
}
