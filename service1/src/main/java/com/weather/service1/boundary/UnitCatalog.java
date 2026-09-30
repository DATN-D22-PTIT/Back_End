package com.weather.service1.boundary;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.common.GeoJsonGeometries;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Danh mục 34 tỉnh + 3.321 xã (thuộc tính, tâm, bbox) nạp từ classpath:geo/** khi khởi động.
 * Tên tỉnh được đồng bộ lại theo administrative_boundaries sau khi seed (xem {@link #updateProvinceNames}).
 */
@Slf4j
@Component
public class UnitCatalog {

    private final Map<String, ProvinceInfo> provinces = new ConcurrentHashMap<>();
    private final Map<String, CommuneInfo> communes;
    private final Map<String, List<CommuneInfo>> communesByProvince;

    public UnitCatalog(GeoResourceStore store, ObjectMapper mapper) {
        try (InputStream in = store.provinces().openDecompressed()) {
            forEachFeature(mapper, in, f -> {
                JsonNode p = f.path("properties");
                ProvinceInfo info = new ProvinceInfo(p.path("code").asText(), p.path("name").asText(),
                        p.path("fullName").asText(), p.path("unitType").asText(),
                        num(p.get("areaKm2")), num(p.get("population")) == null ? null : p.get("population").asLong(),
                        text(p.get("headquarters")), strings(p.get("mergedFrom")), text(p.get("region")),
                        p.path("centroid").get(0).asDouble(), p.path("centroid").get(1).asDouble(), doubles(p.get("bbox")));
                provinces.put(info.code(), info);
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        Map<String, double[]> bboxes = new ConcurrentHashMap<>();
        try (InputStream in = GeoJsonGeometries.open(new ClassPathResource("geo/units-index.json.gz"))) {
            for (JsonNode u : mapper.readTree(in)) {
                if ("COMMUNE".equals(u.path("level").asText())) {
                    bboxes.put(u.path("code").asText(), doubles(u.get("bbox")));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        Map<String, CommuneInfo> all = new LinkedHashMap<>();
        Map<String, List<CommuneInfo>> byProvince = new LinkedHashMap<>();
        store.allCommunes().forEach((pc, resource) -> {
            List<CommuneInfo> list = new ArrayList<>();
            try (InputStream in = resource.openDecompressed()) {
                forEachFeature(mapper, in, f -> {
                    JsonNode p = f.path("properties");
                    String code = p.path("code").asText();
                    CommuneInfo info = new CommuneInfo(code, p.path("name").asText(), p.path("fullName").asText(),
                            p.path("unitType").asText(), p.path("provinceCode").asText(pc), num(p.get("areaKm2")),
                            p.path("centroid").get(0).asDouble(), p.path("centroid").get(1).asDouble(), bboxes.get(code));
                    list.add(info);
                    all.put(code, info);
                });
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            byProvince.put(pc, Collections.unmodifiableList(list));
        });
        this.communes = Collections.unmodifiableMap(all);
        this.communesByProvince = Collections.unmodifiableMap(byProvince);
        log.info("Danh mục đơn vị hành chính: {} tỉnh, {} xã", provinces.size(), communes.size());
    }

    public Collection<ProvinceInfo> provinces() {
        return provinces.values().stream().sorted((a, b) -> a.code().compareTo(b.code())).toList();
    }

    public Optional<ProvinceInfo> province(String code) {
        return code == null ? Optional.empty() : Optional.ofNullable(provinces.get(code));
    }

    public Collection<CommuneInfo> communes() {
        return communes.values();
    }

    public Optional<CommuneInfo> commune(String code) {
        return code == null ? Optional.empty() : Optional.ofNullable(communes.get(code));
    }

    public List<CommuneInfo> communesOf(String provinceCode) {
        return communesByProvince.getOrDefault(provinceCode, List.of());
    }

    /** "TP. Đà Nẵng", "tỉnh Khánh Hòa", "TP. Hồ Chí Minh" — dùng trong nhãn hiển thị. */
    public String provinceLabel(String code) {
        ProvinceInfo p = provinces.get(code);
        if (p == null) {
            return null;
        }
        if (p.name().startsWith("TP.")) {
            return p.name();
        }
        return "Thành phố".equals(p.unitType()) ? "TP. " + p.name() : "tỉnh " + p.name();
    }

    /** Đồng bộ tên tỉnh theo DB (vd. "Khánh Hòa" thay vì biến thể của nguồn). */
    public void updateProvinceNames(Map<String, String> namesByCode) {
        namesByCode.forEach((code, name) -> provinces.computeIfPresent(code, (k, p) ->
                name == null || name.isBlank() || name.equals(p.name()) ? p : p.withName(name)));
    }

    /** Đọc tuần tự từng feature của FeatureCollection (không nạp cả file vào cây JSON). */
    public static void forEachFeature(ObjectMapper mapper, InputStream in, Consumer<JsonNode> consumer) throws IOException {
        try (JsonParser parser = mapper.getFactory().createParser(in)) {
            while (parser.nextToken() != null) {
                if (parser.currentToken() == JsonToken.FIELD_NAME && "features".equals(parser.currentName())) {
                    parser.nextToken();
                    while (parser.nextToken() == JsonToken.START_OBJECT) {
                        consumer.accept(mapper.readTree(parser));
                    }
                    return;
                }
            }
        }
    }

    private static Double num(JsonNode n) {
        return n == null || n.isNull() || !n.isNumber() ? null : n.asDouble();
    }

    private static String text(JsonNode n) {
        return n == null || n.isNull() || n.asText().isBlank() ? null : n.asText();
    }

    private static List<String> strings(JsonNode n) {
        if (n == null || !n.isArray()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        n.forEach(s -> out.add(s.asText()));
        return List.copyOf(out);
    }

    private static double[] doubles(JsonNode n) {
        if (n == null || !n.isArray()) {
            return null;
        }
        double[] out = new double[n.size()];
        for (int i = 0; i < n.size(); i++) {
            out[i] = n.get(i).asDouble();
        }
        return out;
    }

    /** Thuộc tính tỉnh (NamLee1810 + thanglequoc), tâm là điểm nằm trong tỉnh. */
    public record ProvinceInfo(String code, String name, String fullName, String unitType, Double areaKm2,
                               Long population, String headquarters, List<String> mergedFrom, String region,
                               double lon, double lat, double[] bbox) {

        ProvinceInfo withName(String newName) {
            String newFullName = fullName != null && fullName.endsWith(name)
                    ? fullName.substring(0, fullName.length() - name.length()) + newName.replaceFirst("^TP\\. ", "")
                    : fullName;
            return new ProvinceInfo(code, newName, newFullName, unitType, areaKm2, population, headquarters,
                    mergedFrom, region, lon, lat, bbox);
        }
    }

    /** Thuộc tính xã/phường/đặc khu, tâm là điểm nằm trong xã (đặc khu: đảo chính). */
    public record CommuneInfo(String code, String name, String fullName, String unitType, String provinceCode,
                              Double areaKm2, double lon, double lat, double[] bbox) {
    }
}
