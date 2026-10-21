package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.constant.PreferenceValues;
import com.weather.service1.dto.request.PreferencesRequest;
import com.weather.service1.dto.response.PreferencesResponse;
import com.weather.service1.mapper.UserPreferenceMapper;
import com.weather.service1.model.UserPreference;
import com.weather.service1.repository.UserPreferenceRepository;
import com.weather.service1.service.PreferenceService;
import com.weather.service1.util.CurrentUserUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Tùy chọn cá nhân (UC6.4) trên user_preferences: đọc bằng projection, ghi một lượt findAndModify $set các trường được gửi +
 * updatedAt (upsert theo _id = userId). Vị trí mặc định tra trong danh mục tỉnh ({@link UnitCatalog}).
 */
@Service
@RequiredArgsConstructor
public class PreferenceServiceImpl implements PreferenceService {

    private static final String FIELD_DEFAULT_REGION = "defaultRegionCode";
    private static final String FIELD_TEMP_UNIT = "tempUnit";
    private static final String FIELD_WIND_UNIT = "windUnit";
    private static final String FIELD_LANGUAGE = "language";
    private static final String FIELD_THEME_MODE = "themeMode";

    private final UserPreferenceRepository preferenceRepository;
    private final UserPreferenceMapper preferenceMapper;
    private final UnitCatalog catalog;

    @Override
    public PreferencesResponse get(String userId) {
        String uid = CurrentUserUtils.requireUser(userId);
        return response(preferenceRepository.findPersonalById(uid).orElse(null));
    }

    @Override
    public PreferencesResponse update(String userId, PreferencesRequest request) {
        String uid = CurrentUserUtils.requireUser(userId);
        Map<String, String> fields = new LinkedHashMap<>();
        String region = trim(request.defaultRegionCode());
        if (region != null) {
            if (catalog.province(region).isEmpty()) {
                throw AppException.badRequest("preferences.defaultRegion.invalid", region);
            }
            fields.put(FIELD_DEFAULT_REGION, region);
        }
        putChecked(fields, FIELD_TEMP_UNIT, request.tempUnit(), PreferenceValues.TEMP_UNITS);
        putChecked(fields, FIELD_WIND_UNIT, request.windUnit(), PreferenceValues.WIND_UNITS);
        putChecked(fields, FIELD_LANGUAGE, request.language(), PreferenceValues.LANGUAGES);
        putChecked(fields, FIELD_THEME_MODE, request.themeMode(), PreferenceValues.THEME_MODES);
        if (fields.isEmpty()) {
            throw AppException.badRequest("preferences.empty");
        }
        return response(preferenceRepository.setPersonal(uid, fields, Instant.now()));
    }

    private PreferencesResponse response(UserPreference pref) {
        String code = pref == null ? null : pref.getDefaultRegionCode();
        UnitCatalog.ProvinceInfo region = code == null ? null : catalog.province(code).orElse(null);
        return preferenceMapper.toPreferences(pref, region);
    }

    /**
     * Giá trị khác null phải thuộc {@code allowed} (phân biệt hoa thường như frontend), sai -> 400
     * preferences.&lt;field&gt;.invalid.
     */
    private static void putChecked(Map<String, String> fields, String field, String value, Set<String> allowed) {
        String v = trim(value);
        if (v == null) {
            return;
        }
        if (!allowed.contains(v)) {
            throw AppException.badRequest("preferences." + field + ".invalid", v);
        }
        fields.put(field, v);
    }

    /** null hoặc rỗng -> null (không đổi trường đó). */
    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
