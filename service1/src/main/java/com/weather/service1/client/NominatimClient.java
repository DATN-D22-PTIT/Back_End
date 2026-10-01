package com.weather.service1.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.SearchCodes;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.ratelimiter.RateLimiter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Nominatim (OSM): /search (countrycodes=vn, accept-language=vi) và /reverse. Tuân thủ chính sách sử dụng:
 * User-Agent riêng, tối đa 1 request/giây cho toàn service (không gọi theo từng phím gõ), kết quả được cache.
 */
@Component
public class NominatimClient {

    private static final Set<String> ADMIN_TYPES = Set.of("country", "state", "province", "region", "county",
            "district", "city_district", "municipality", "city", "town", "administrative");

    /** Cấp dưới xã/phường trong address của Nominatim (không dùng suburb/city: đó là đơn vị hành chính cũ). */
    private static final List<String> LOCALITY_KEYS = List.of("quarter", "neighbourhood", "city_block", "hamlet",
            "residential", "isolated_dwelling", "allotments");

    private final RestClient http;
    private final ObjectMapper mapper;
    private final CircuitBreaker breaker;
    private final RateLimiter limiter;
    private final AppProperties.Upstream props;

    public NominatimClient(@Qualifier("nominatimRestClient") RestClient http, ObjectMapper mapper,
                           @Qualifier("nominatimCircuitBreaker") CircuitBreaker breaker,
                           @Qualifier("nominatimRateLimiter") RateLimiter limiter, AppProperties props) {
        this.http = http;
        this.mapper = mapper;
        this.breaker = breaker;
        this.limiter = limiter;
        this.props = props.getGeo().getNominatim();
    }

    public Optional<List<ExternalPlace>> search(String q, int limit) {
        if (!props.isEnabled()) {
            return Optional.empty();
        }
        return GuardedCall.run("Nominatim search", breaker, limiter, () -> {
            String body = http.get().uri(props.getBaseUrl() + "/search?q={q}&format=jsonv2&countrycodes=vn"
                                    + "&accept-language=vi&addressdetails=1&limit={limit}", q, Math.min(20, limit + 3))
                    .accept(MediaType.APPLICATION_JSON).retrieve().body(String.class);
            List<ExternalPlace> out = new ArrayList<>();
            for (JsonNode item : read(body)) {
                ExternalPlace p = toPlace(item);
                if (p != null) {
                    out.add(p);
                }
            }
            return out;
        });
    }

    /** Địa chỉ cấp đường / POI tại tọa độ (zoom 18). Optional.empty(): không gọi được. */
    public Optional<ReverseAddress> reverse(double lat, double lon) {
        if (!props.isEnabled()) {
            return Optional.empty();
        }
        return GuardedCall.run("Nominatim reverse", breaker, limiter, () -> {
            String body = http.get().uri(props.getBaseUrl() + "/reverse?lat={lat}&lon={lon}&format=jsonv2"
                            + "&accept-language=vi&zoom=18&addressdetails=1", lat, lon)
                    .accept(MediaType.APPLICATION_JSON).retrieve().body(String.class);
            JsonNode root = read(body);
            if (root.has("error")) {
                return new ReverseAddress(null, null, null);
            }
            JsonNode a = root.path("address");
            String country = a.path("country_code").asText(null);
            String road = a.path("road").asText(null);
            String house = a.path("house_number").asText(null);
            String streetLine = road == null ? null : (house == null ? road : house + " " + road);
            if (streetLine == null) {
                // Phố cổ, khu dân cư, thôn/xóm... khi điểm không nằm trên một con đường có tên.
                streetLine = firstText(a, LOCALITY_KEYS);
            }
            String name = root.path("name").asText("");
            String category = root.path("category").asText("");
            boolean poi = !name.isBlank() && !category.equals("boundary") && !category.equals("place")
                    && !category.equals("highway") && !name.equals(road);
            return new ReverseAddress(poi ? name : null, streetLine, country == null ? null : country.toLowerCase(Locale.ROOT));
        });
    }

    private ExternalPlace toPlace(JsonNode item) {
        String name = item.path("name").asText("");
        JsonNode a = item.path("address");
        String road = a.path("road").asText(null);
        String house = a.path("house_number").asText(null);
        String streetLine = road == null ? null : (house == null ? road : house + " " + road);
        if (name.isBlank()) {
            name = streetLine;
        }
        if (name == null || name.isBlank()) {
            return null;
        }
        String category = item.path("category").asText("");
        String addressType = item.path("addresstype").asText("");
        boolean admin = category.equals("boundary") || (category.equals("place") && ADMIN_TYPES.contains(item.path("type").asText("")))
                || ADMIN_TYPES.contains(addressType);
        boolean address = addressType.equals("road") || addressType.equals("house") || addressType.equals("building") && house != null;
        List<Double> bbox = null;
        JsonNode bb = item.path("boundingbox");
        if (bb.isArray() && bb.size() == 4) {
            // Nominatim boundingbox = [minLat, maxLat, minLon, maxLon] (chuỗi)
            bbox = List.of(bb.get(2).asDouble(), bb.get(0).asDouble(), bb.get(3).asDouble(), bb.get(1).asDouble());
        }
        String country = a.path("country_code").asText(null);
        return new ExternalPlace(SearchCodes.SOURCE_NOMINATIM, "nominatim:" + item.path("osm_type").asText("") + item.path("osm_id").asText(""),
                address ? SearchCodes.TYPE_ADDRESS : SearchCodes.TYPE_POI, name, address || name.equals(streetLine) ? null : streetLine,
                country == null ? null : country.toLowerCase(Locale.ROOT),
                item.path("lat").asDouble(), item.path("lon").asDouble(), bbox, admin);
    }

    private static String firstText(JsonNode node, List<String> keys) {
        for (String k : keys) {
            String v = node.path(k).asText(null);
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    private JsonNode read(String body) {
        try {
            return mapper.readTree(body == null ? "[]" : body);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** poiName / street có thể null; countryCode viết thường. */
    public record ReverseAddress(String poiName, String street, String countryCode) {

        /** "Hồ Hoàn Kiếm, 12 Đinh Tiên Hoàng" hoặc chỉ một trong hai. */
        public String line() {
            if (poiName != null && street != null) {
                return poiName + ", " + street;
            }
            return poiName != null ? poiName : street;
        }
    }
}
