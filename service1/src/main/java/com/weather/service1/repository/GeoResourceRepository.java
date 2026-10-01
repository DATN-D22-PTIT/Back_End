package com.weather.service1.repository;

import com.weather.service1.model.GeoJsonResource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nạp sẵn vào bộ nhớ các file GeoJSON đã nén (classpath:geo/provinces.geojson.gz, geo/communes/{pc}.geojson.gz)
 * để trả thẳng cho client (Content-Encoding: gzip) kèm ETag = SHA-256 của file.
 */
@Slf4j
@Repository
public class GeoResourceRepository {

    private static final Pattern COMMUNE_FILE = Pattern.compile("(\\d{2})\\.geojson\\.gz");

    private final GeoJsonResource provinces;
    private final Map<String, GeoJsonResource> communes;

    public GeoResourceRepository() {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        try {
            this.provinces = load(resolver.getResource("classpath:geo/provinces.geojson.gz"));
            Map<String, GeoJsonResource> map = new TreeMap<>();
            for (Resource r : resolver.getResources("classpath*:geo/communes/*.geojson.gz")) {
                Matcher m = COMMUNE_FILE.matcher(r.getFilename() == null ? "" : r.getFilename());
                if (m.matches()) {
                    map.put(m.group(1), load(r));
                }
            }
            this.communes = Collections.unmodifiableMap(map);
        } catch (IOException e) {
            throw new UncheckedIOException("Không nạp được dữ liệu ranh giới geo/**", e);
        }
        log.info("Đã nạp ranh giới: tỉnh {} KB gz, {} file xã theo tỉnh", provinces.gzip().length / 1024, communes.size());
    }

    public GeoJsonResource provinces() {
        return provinces;
    }

    public Optional<GeoJsonResource> communes(String provinceCode) {
        return Optional.ofNullable(communes.get(provinceCode));
    }

    public Map<String, GeoJsonResource> allCommunes() {
        return communes;
    }

    private static GeoJsonResource load(Resource resource) throws IOException {
        byte[] bytes;
        try (InputStream in = resource.getInputStream()) {
            bytes = in.readAllBytes();
        }
        return new GeoJsonResource(bytes, sha256(bytes));
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 32);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

}
