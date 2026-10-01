package com.weather.service1.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.commons.i18n.Messages;
import com.weather.service1.constant.GeoResources;
import com.weather.service1.dto.response.SearchResponse;
import com.weather.service1.mapper.AdministrativeBoundaryMapper;
import com.weather.service1.mapper.LandmarkMapper;
import com.weather.service1.model.Landmark;
import com.weather.service1.util.GeoMathUtils;
import com.weather.service1.util.TextUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Chỉ mục tìm kiếm trong bộ nhớ: 34 tỉnh, 3.321 xã, địa danh (geo/landmarks.json, đọc qua {@link LandmarkMapper} như seeder).
 * So khớp không dấu: trùng khớp, tiền tố, và theo từ (các từ trước phải trùng nguyên từ, từ cuối là tiền tố);
 * tên tỉnh được dùng làm ngữ cảnh ("hoan kiem ha noi").
 * Nhóm địa danh trong phụ đề được dịch theo ngôn ngữ của request (khóa geo.landmark.category.*), tên địa danh/xã/tỉnh giữ nguyên.
 */
@Slf4j
@Component
@Order(15)
public class LocalSearchIndex implements ApplicationRunner {

    /** Tên gọi khác của hai đặc khu (đúng nhãn trên bản đồ: "Quần đảo Hoàng Sa", "Quần đảo Trường Sa"). */
    private static final Map<String, List<String>> ALIASES = Map.of(
            "20333", List.of("Quần đảo Hoàng Sa", "Huyện đảo Hoàng Sa", "Hoàng Sa"),
            "22736", List.of("Quần đảo Trường Sa", "Huyện đảo Trường Sa", "Trường Sa"));

    private static final String CATEGORY_KEY_PREFIX = "geo.landmark.category.";

    private final UnitCatalog catalog;
    private final Messages messages;
    private final AdministrativeBoundaryMapper boundaryMapper;
    private final LandmarkMapper landmarkMapper;
    private final List<Landmark> landmarks;
    private volatile List<Entry> entries;

    public LocalSearchIndex(UnitCatalog catalog, ObjectMapper mapper, Messages messages,
                            AdministrativeBoundaryMapper boundaryMapper, LandmarkMapper landmarkMapper) {
        this.catalog = catalog;
        this.messages = messages;
        this.boundaryMapper = boundaryMapper;
        this.landmarkMapper = landmarkMapper;
        List<Landmark> list = new ArrayList<>();
        try (InputStream in = new ClassPathResource(GeoResources.LANDMARKS).getInputStream()) {
            for (JsonNode l : mapper.readTree(in)) {
                list.add(landmarkMapper.toModel(l, null, null));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        this.landmarks = List.copyOf(list);
        rebuild();
    }

    /** Dựng lại sau khi seed để tên tỉnh theo đúng administrative_boundaries. */
    @Override
    public void run(ApplicationArguments args) {
        rebuild();
    }

    public void rebuild() {
        List<Entry> list = new ArrayList<>();
        catalog.provinces().forEach(p -> list.add(provinceEntry(p)));
        catalog.communes().forEach(c -> list.add(communeEntry(c)));
        landmarks.forEach(l -> list.add(landmarkEntry(l)));
        this.entries = List.copyOf(list);
        log.debug("Chỉ mục tìm kiếm nội bộ: {} mục", list.size());
    }

    /** Tìm theo chuỗi đã chuẩn hóa. lat/lon (có thể null) dùng để ưu tiên mục gần hơn khi điểm bằng nhau. */
    public List<SearchResponse.Item> search(String normalizedQuery, int limit, Double lat, Double lon) {
        List<String> tokens = TextUtils.tokens(normalizedQuery);
        if (tokens.isEmpty()) {
            return List.of();
        }
        List<Scored> scored = new ArrayList<>();
        for (Entry e : entries) {
            double s = score(e, normalizedQuery, tokens);
            if (s <= 0) {
                continue;
            }
            if (lat != null && lon != null) {
                s -= Math.min(3.0, GeoMathUtils.distanceKm(lat, lon, e.item.lat(), e.item.lon()) / 300.0);
            }
            scored.add(new Scored(e, s));
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed()
                .thenComparingInt(x -> x.entry.typeOrder)
                .thenComparingInt(x -> x.entry.normName.length()));
        return scored.stream().limit(limit).map(x -> localized(x.entry)).toList();
    }

    /** Mục nội bộ của xã (dùng thay kết quả ngoài nằm trong vùng đặc khu). */
    public Optional<SearchResponse.Item> commune(String code) {
        return catalog.commune(code).map(c -> communeEntry(c).item);
    }

    private static double score(Entry e, String q, List<String> tokens) {
        double base;
        if (e.normName.equals(q)) {
            base = 100;
        } else if (e.normFull.equals(q) || e.normAliases.contains(q)) {
            base = 96;
        } else if (e.normAliases.stream().anyMatch(a -> a.startsWith(q))) {
            base = 84;
        } else if (e.normName.startsWith(q)) {
            base = 85 - Math.min(10, (e.normName.length() - q.length()) / 3.0);
        } else if (e.normFull.startsWith(q)) {
            base = 80 - Math.min(10, (e.normFull.length() - q.length()) / 3.0);
        } else if (tokensMatch(e, tokens)) {
            base = (" " + e.normFull + " ").contains(" " + q) ? 70 : 60;
        } else if (q.length() >= 3 && e.normName.contains(q)) {
            base = 40;
        } else {
            return 0;
        }
        return base + e.boost;
    }

    /** Mọi từ (trừ từ cuối) trùng nguyên một từ, từ cuối là tiền tố; ít nhất một từ thuộc tên chính của mục. */
    private static boolean tokensMatch(Entry e, List<String> tokens) {
        boolean ownHit = false;
        for (int i = 0; i < tokens.size(); i++) {
            String t = tokens.get(i);
            boolean last = i == tokens.size() - 1;
            boolean own = matches(e.ownTokens, t, last);
            if (!own && !matches(e.contextTokens, t, last)) {
                return false;
            }
            ownHit |= own;
        }
        return ownHit;
    }

    private static boolean matches(Set<String> words, String token, boolean prefix) {
        if (!prefix) {
            return words.contains(token);
        }
        for (String w : words) {
            if (w.startsWith(token)) {
                return true;
            }
        }
        return false;
    }

    private Entry provinceEntry(UnitCatalog.ProvinceInfo p) {
        return new Entry(boundaryMapper.toSearchItem(p), p.name(), p.fullName(), List.of(), 8, 0);
    }

    private Entry communeEntry(UnitCatalog.CommuneInfo c) {
        String provinceName = catalog.province(c.provinceCode()).map(UnitCatalog.ProvinceInfo::name).orElse("");
        SearchResponse.Item item = boundaryMapper.toSearchItem(c, catalog.provinceLabel(c.provinceCode()));
        return new Entry(item, c.name(), c.fullName(), List.of(provinceName), 4, 1, ALIASES.getOrDefault(c.code(), List.of()));
    }

    private Entry landmarkEntry(Landmark l) {
        String provinceCode = l.getProvinceCode();
        String communeCode = l.getCommuneCode();
        String communeFull = catalog.commune(communeCode).map(UnitCatalog.CommuneInfo::fullName).orElse(null);
        String provinceLabel = catalog.provinceLabel(provinceCode);
        String place = communeFull == null ? provinceLabel : communeFull + ", " + provinceLabel;
        String category = l.getCategory() == null ? "" : l.getCategory();
        SearchResponse.Item item = landmarkMapper.toSearchItem(l, subtitle(category, place));
        String provinceName = catalog.province(provinceCode).map(UnitCatalog.ProvinceInfo::name).orElse("");
        String communeName = catalog.commune(communeCode).map(UnitCatalog.CommuneInfo::name).orElse("");
        Entry entry = new Entry(item, item.name(), item.name(), List.of(provinceName, communeName), 3, 2);
        if (!category.isBlank()) {
            entry.categoryKey = CATEGORY_KEY_PREFIX + TextUtils.normalize(category).replace(' ', '_');
            entry.place = place;
        }
        return entry;
    }

    private static String subtitle(String category, String place) {
        return category + (place == null ? "" : " · " + place);
    }

    /** Mục trả về: địa danh có nhóm đã dịch thì thay phụ đề theo ngôn ngữ hiện tại (không có bản dịch: giữ nhóm gốc). */
    private SearchResponse.Item localized(Entry e) {
        if (e.categoryKey == null || !messages.exists(e.categoryKey)) {
            return e.item;
        }
        return e.item.withSubtitle(subtitle(messages.get(e.categoryKey), e.place));
    }

    private static final class Entry {
        final SearchResponse.Item item;
        final String normName;
        final String normFull;
        final Set<String> ownTokens;
        final Set<String> contextTokens;
        final List<String> normAliases;
        final double boost;
        final int typeOrder;
        /** Khóa message của nhóm địa danh (chỉ mục LANDMARK) và phần địa chỉ đi sau nhóm trong phụ đề. */
        String categoryKey;
        String place;

        Entry(SearchResponse.Item item, String name, String fullName, List<String> context, double boost, int typeOrder) {
            this(item, name, fullName, context, boost, typeOrder, List.of());
        }

        Entry(SearchResponse.Item item, String name, String fullName, List<String> context, double boost, int typeOrder,
              List<String> aliases) {
            this.item = item;
            this.normName = TextUtils.normalize(name);
            this.normFull = TextUtils.normalize(fullName);
            this.ownTokens = new HashSet<>(TextUtils.tokens(normFull));
            this.ownTokens.addAll(TextUtils.tokens(normName));
            // "TP. Hồ Chí Minh" -> cũng khớp "thanh pho", "tp".
            if (normName.startsWith("tp ")) {
                this.ownTokens.addAll(List.of("thanh", "pho"));
            }
            this.normAliases = aliases.stream().map(TextUtils::normalize).toList();
            this.normAliases.forEach(a -> ownTokens.addAll(TextUtils.tokens(a)));
            this.contextTokens = new HashSet<>();
            context.forEach(c -> contextTokens.addAll(TextUtils.tokens(TextUtils.normalize(c))));
            this.boost = boost;
            this.typeOrder = typeOrder;
        }
    }

    private record Scored(Entry entry, double score) {
    }
}
