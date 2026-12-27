package com.weather.chatbot.component;

import com.weather.chatbot.constant.PlaceAliases;
import com.weather.chatbot.model.AdministrativeProvince;
import com.weather.chatbot.repository.AdministrativeProvinceRepository;
import com.weather.chatbot.util.TextUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Tìm tên tỉnh / thành (hiện hành, tỉnh cũ, cách gọi thông dụng) trong câu nói. Danh mục lấy từ database. */
@Component
@RequiredArgsConstructor
public class ProvinceGazetteer {

    private final AdministrativeProvinceRepository repository;

    private volatile Map<String, Place> index;

    /** Địa điểm đã xác định: mã dùng gọi API, mã tỉnh chứa nó và tên hiển thị. */
    public record Place(String code, String provinceCode, String name) {
    }

    /** Địa danh xuất hiện sớm nhất trong câu (cùng vị trí thì lấy tên dài hơn). */
    public Optional<Place> find(String message) {
        String text = " " + TextUtils.words(message) + " ";
        Place best = null;
        int bestAt = Integer.MAX_VALUE;
        int bestLength = 0;
        for (Map.Entry<String, Place> e : index().entrySet()) {
            int at = text.indexOf(" " + e.getKey() + " ");
            if (at >= 0 && (at < bestAt || (at == bestAt && e.getKey().length() > bestLength))) {
                best = e.getValue();
                bestAt = at;
                bestLength = e.getKey().length();
            }
        }
        return Optional.ofNullable(best);
    }

    /** Mã các tỉnh được nhắc trong câu (kể cả qua tên cũ / tên gọi khác), không trùng. */
    public Set<String> provinceCodesIn(String message) {
        String text = " " + TextUtils.words(message) + " ";
        Set<String> codes = new HashSet<>();
        index().forEach((key, place) -> {
            if (text.contains(" " + key + " ")) {
                codes.add(place.provinceCode());
            }
        });
        return codes;
    }

    /**
     * Các tỉnh được nhắc trong câu, theo thứ tự xuất hiện, mỗi tỉnh một lần ("Hà Nội có lạnh hơn Đà Nẵng không" -> Hà Nội,
     * Đà Nẵng). Tên nằm trong một tên dài hơn đã khớp thì bỏ qua.
     */
    public List<Place> placesIn(String message) {
        String text = " " + TextUtils.words(message) + " ";
        List<int[]> spans = new ArrayList<>();
        List<Place> found = new ArrayList<>();
        index().forEach((key, place) -> {
            int at = text.indexOf(" " + key + " ");
            while (at >= 0) {
                spans.add(new int[]{at, key.length(), found.size()});
                found.add(place);
                at = text.indexOf(" " + key + " ", at + 1);
            }
        });
        spans.sort(Comparator.<int[]>comparingInt(s -> s[0]).thenComparing(s -> -s[1]));
        List<Place> places = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        int end = -1;
        for (int[] s : spans) {
            if (s[0] < end) {
                continue;
            }
            end = s[0] + s[1] + 1;
            Place place = found.get(s[2]);
            if (codes.add(place.provinceCode())) {
                places.add(place);
            }
        }
        return places;
    }

    private Map<String, Place> index() {
        Map<String, Place> current = index;
        if (current != null) {
            return current;
        }
        List<AdministrativeProvince> provinces = repository.findProvinces();
        Map<String, Place> built = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        for (AdministrativeProvince p : provinces) {
            names.put(p.getId(), p.getName());
            if (p.getMergedFrom() != null) {
                for (String old : p.getMergedFrom()) {
                    boolean same = old.equals(p.getName()) || old.startsWith("Thành phố ");
                    String label = same ? p.getName() : old + " (" + p.getName() + ")";
                    built.put(TextUtils.words(old.replaceFirst("^Thành phố ", "")), new Place(p.getId(), p.getId(), label));
                }
            }
        }
        // Tên hiện hành ghi sau để thắng tên cũ trùng.
        for (AdministrativeProvince p : provinces) {
            built.put(TextUtils.words(p.getName()), new Place(p.getId(), p.getId(), p.getName()));
        }
        PlaceAliases.ALIASES.forEach((key, alias) -> {
            String province = names.get(alias.provinceCode());
            if (province != null) {
                String label = alias.name().equals(province) ? province : alias.name() + " (" + province + ")";
                built.put(key, new Place(alias.provinceCode(), alias.provinceCode(), label));
            }
        });
        // Database chưa nạp ranh giới thì không nhớ kết quả rỗng.
        if (!provinces.isEmpty()) {
            index = built;
        }
        return built;
    }
}
