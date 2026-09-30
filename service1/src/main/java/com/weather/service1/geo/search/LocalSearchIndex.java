package com.weather.service1.geo.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.boundary.UnitCatalog;
import com.weather.service1.common.GeoMath;
import com.weather.service1.common.TextNormalizer;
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
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Chỉ mục tìm kiếm trong bộ nhớ: 34 tỉnh, 3.321 xã, địa danh (geo/landmarks.json).
 * So khớp không dấu: trùng khớp, tiền tố, và theo từ (các từ trước phải trùng nguyên từ, từ cuối là tiền tố);
 * tên tỉnh được dùng làm ngữ cảnh ("hoan kiem ha noi").
 */
@Slf4j
@Component
@Order(15)
public class LocalSearchIndex implements ApplicationRunner {

    /** Tên gọi khác của hai đặc khu (đúng nhãn trên bản đồ: "Quần đảo Hoàng Sa", "Quần đảo Trường Sa"). */
    private static final Map<String, List<String>> ALIASES = Map.of(
            "20333", List.of("Quần đảo Hoàng Sa", "Huyện đảo Hoàng Sa", "Hoàng Sa"),
            "22736", List.of("Quần đảo Trường Sa", "Huyện đảo Trường Sa", "Trường Sa"));

    private final UnitCatalog catalog;
    private final JsonNode landmarks;
    private volatile List<Entry> entries;

    public LocalSearchIndex(UnitCatalog catalog, ObjectMapper mapper) {
        this.catalog = catalog;
        try (InputStream in = new ClassPathResource("geo/landmarks.json").getInputStream()) {
            this.landmarks = mapper.readTree(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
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
    public List<SearchItem> search(String normalizedQuery, int limit, Double lat, Double lon) {
        List<String> tokens = TextNormalizer.tokens(normalizedQuery);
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
                s -= Math.min(3.0, GeoMath.distanceKm(lat, lon, e.item.lat(), e.item.lon()) / 300.0);
            }
            scored.add(new Scored(e, s));
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed()
                .thenComparingInt(x -> x.entry.typeOrder)
                .thenComparingInt(x -> x.entry.normName.length()));
        return scored.stream().limit(limit).map(x -> x.entry.item).toList();
    }

    /** Mục nội bộ của xã (dùng thay kết quả ngoài nằm trong vùng đặc khu). */
    public Optional<SearchItem> commune(String code) {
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
        SearchItem item = new SearchItem("province:" + p.code(), "PROVINCE", p.name(), p.fullName(), p.lat(), p.lon(),
                box(p.bbox()), p.code(), null, "LOCAL");
        return new Entry(item, p.name(), p.fullName(), List.of(), 8, 0);
    }

    private Entry communeEntry(UnitCatalog.CommuneInfo c) {
        String provinceName = catalog.province(c.provinceCode()).map(UnitCatalog.ProvinceInfo::name).orElse("");
        SearchItem item = new SearchItem("commune:" + c.code(), "COMMUNE", c.fullName(), catalog.provinceLabel(c.provinceCode()),
                c.lat(), c.lon(), box(c.bbox()), c.provinceCode(), c.code(), "LOCAL");
        return new Entry(item, c.name(), c.fullName(), List.of(provinceName), 4, 1, ALIASES.getOrDefault(c.code(), List.of()));
    }

    private Entry landmarkEntry(JsonNode l) {
        String provinceCode = l.path("provinceCode").asText(null);
        String communeCode = l.path("communeCode").asText(null);
        String communeFull = catalog.commune(communeCode).map(UnitCatalog.CommuneInfo::fullName).orElse(null);
        String provinceLabel = catalog.provinceLabel(provinceCode);
        String place = communeFull == null ? provinceLabel : communeFull + ", " + provinceLabel;
        String subtitle = l.path("category").asText("") + (place == null ? "" : " · " + place);
        SearchItem item = new SearchItem("landmark:" + l.path("id").asText(), "LANDMARK", l.path("name").asText(), subtitle,
                l.path("lat").asDouble(), l.path("lon").asDouble(), null, provinceCode, communeCode, "LOCAL");
        String provinceName = catalog.province(provinceCode).map(UnitCatalog.ProvinceInfo::name).orElse("");
        String communeName = catalog.commune(communeCode).map(UnitCatalog.CommuneInfo::name).orElse("");
        return new Entry(item, item.name(), item.name(), List.of(provinceName, communeName), 3, 2);
    }

    private static List<Double> box(double[] bbox) {
        return bbox == null ? null : Arrays.stream(bbox).boxed().toList();
    }

    private static final class Entry {
        final SearchItem item;
        final String normName;
        final String normFull;
        final Set<String> ownTokens;
        final Set<String> contextTokens;
        final List<String> normAliases;
        final double boost;
        final int typeOrder;

        Entry(SearchItem item, String name, String fullName, List<String> context, double boost, int typeOrder) {
            this(item, name, fullName, context, boost, typeOrder, List.of());
        }

        Entry(SearchItem item, String name, String fullName, List<String> context, double boost, int typeOrder,
              List<String> aliases) {
            this.item = item;
            this.normName = TextNormalizer.normalize(name);
            this.normFull = TextNormalizer.normalize(fullName);
            this.ownTokens = new HashSet<>(TextNormalizer.tokens(normFull));
            this.ownTokens.addAll(TextNormalizer.tokens(normName));
            // "TP. Hồ Chí Minh" -> cũng khớp "thanh pho", "tp".
            if (normName.startsWith("tp ")) {
                this.ownTokens.addAll(List.of("thanh", "pho"));
            }
            this.normAliases = aliases.stream().map(TextNormalizer::normalize).toList();
            this.normAliases.forEach(a -> ownTokens.addAll(TextNormalizer.tokens(a)));
            this.contextTokens = new HashSet<>();
            context.forEach(c -> contextTokens.addAll(TextNormalizer.tokens(TextNormalizer.normalize(c))));
            this.boost = boost;
            this.typeOrder = typeOrder;
        }
    }

    private record Scored(Entry entry, double score) {
    }
}
