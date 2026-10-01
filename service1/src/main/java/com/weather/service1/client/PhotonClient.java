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
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Photon (komoot) autocomplete: giới hạn bbox Việt Nam + Biển Đông, không gửi tham số lang, rate limit 2 req/s.
 */
@Component
public class PhotonClient {

    private static final Set<String> ADMIN_PLACES = Set.of("country", "state", "province", "region", "county",
            "district", "city_district", "municipality", "city", "town", "borough");

    private final RestClient http;
    private final ObjectMapper mapper;
    private final CircuitBreaker breaker;
    private final RateLimiter limiter;
    private final AppProperties.Upstream props;
    private final String bbox;

    public PhotonClient(@Qualifier("photonRestClient") RestClient http, ObjectMapper mapper,
                        @Qualifier("photonCircuitBreaker") CircuitBreaker breaker,
                        @Qualifier("photonRateLimiter") RateLimiter limiter, AppProperties props) {
        this.http = http;
        this.mapper = mapper;
        this.breaker = breaker;
        this.limiter = limiter;
        this.props = props.getGeo().getPhoton();
        this.bbox = props.getGeo().getSearchBbox();
    }

    /** Optional.empty(): không gọi được (tắt, hết lượt, mạch mở, lỗi). */
    public Optional<List<ExternalPlace>> search(String q, int limit, Double lat, Double lon) {
        if (!props.isEnabled()) {
            return Optional.empty();
        }
        return GuardedCall.run("Photon", breaker, limiter, () -> {
            UriComponentsBuilder uri = UriComponentsBuilder.fromHttpUrl(props.getBaseUrl()).path("/api")
                    .queryParam("q", q)
                    .queryParam("limit", Math.min(15, limit + 4))
                    .queryParam("bbox", bbox);
            if (lat != null && lon != null) {
                uri.queryParam("lat", lat).queryParam("lon", lon);
            }
            String body = http.get().uri(uri.encode().build().toUri()).accept(MediaType.APPLICATION_JSON)
                    .retrieve().body(String.class);
            return parse(body);
        });
    }

    List<ExternalPlace> parse(String body) {
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<ExternalPlace> out = new ArrayList<>();
        for (JsonNode f : root.path("features")) {
            JsonNode p = f.path("properties");
            JsonNode c = f.path("geometry").path("coordinates");
            if (c.size() < 2) {
                continue;
            }
            String osmKey = p.path("osm_key").asText("");
            String osmValue = p.path("osm_value").asText("");
            String type = p.path("type").asText("");
            String street = p.path("street").asText(null);
            String house = p.path("housenumber").asText(null);
            String name = p.path("name").asText(null);
            String streetLine = street == null ? null : (house == null ? street : house + " " + street);
            if (name == null) {
                name = streetLine;
            }
            if (name == null) {
                continue;
            }
            // ADDRESS: đường / nhà / tòa nhà; mọi đối tượng có tên riêng khác (amenity, tourism, shop...) là POI.
            boolean address = "highway".equals(osmKey) || "building".equals(osmKey) || "street".equals(type)
                    || ("place".equals(osmKey) && "house".equals(osmValue));
            boolean admin = "boundary".equals(osmKey) || ("place".equals(osmKey) && ADMIN_PLACES.contains(osmValue));
            List<Double> bbox = null;
            JsonNode extent = p.path("extent");
            if (extent.isArray() && extent.size() == 4) {
                // Photon extent = [minLon, maxLat, maxLon, minLat]
                bbox = List.of(extent.get(0).asDouble(), extent.get(3).asDouble(), extent.get(2).asDouble(), extent.get(1).asDouble());
            }
            String country = p.path("countrycode").asText(null);
            out.add(new ExternalPlace(SearchCodes.SOURCE_PHOTON, "photon:" + p.path("osm_type").asText("") + p.path("osm_id").asText(""),
                    address ? SearchCodes.TYPE_ADDRESS : SearchCodes.TYPE_POI, name, address && !name.equals(streetLine) ? streetLine : null,
                    country == null ? null : country.toLowerCase(Locale.ROOT),
                    c.get(1).asDouble(), c.get(0).asDouble(), bbox, admin));
        }
        return out;
    }
}
