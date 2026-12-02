package com.weather.chatbot.component;

import com.weather.chatbot.client.WeatherPlatformClient;
import com.weather.chatbot.util.TextUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;

/**
 * Đổi một địa danh người dùng gõ thành địa điểm có mã: tỉnh / thành tra trong danh mục (kể cả tên cũ, cách gọi thông dụng),
 * xã / phường tra qua service2. Chỉ nhận kết quả trùng đúng tên, không đoán địa điểm gần giống.
 */
@Component
@RequiredArgsConstructor
public class PlaceResolver {

    private final ProvinceGazetteer gazetteer;
    private final WeatherPlatformClient platformClient;

    public Optional<ProvinceGazetteer.Place> resolve(String text, String bearerToken) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        Optional<ProvinceGazetteer.Place> known = gazetteer.find(text);
        if (known.isPresent()) {
            return known;
        }
        String wanted = TextUtils.words(text);
        return platformClient.searchLocations(text.trim(), bearerToken).stream()
                .filter(f -> TextUtils.words(string(f.get("name")))
                        .replaceFirst("^(tinh|thanh pho|phuong|xa|dac khu) ", "").equals(wanted))
                .min((x, y) -> Boolean.compare(!"PROVINCE".equals(x.get("level")), !"PROVINCE".equals(y.get("level"))))
                .map(this::toPlace)
                .filter(place -> place.code() != null);
    }

    private ProvinceGazetteer.Place toPlace(Map<String, Object> found) {
        String code = string(found.get("locationId"));
        String province = "PROVINCE".equals(found.get("level")) ? code : string(found.get("parentId"));
        String name = found.get("fullName") != null ? string(found.get("fullName")) : string(found.get("name"));
        return new ProvinceGazetteer.Place(code.isEmpty() ? null : code, province.isEmpty() ? null : province, name);
    }

    private String string(Object value) {
        return value instanceof String s ? s : "";
    }
}
