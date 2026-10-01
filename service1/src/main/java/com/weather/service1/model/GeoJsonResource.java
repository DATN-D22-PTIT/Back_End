package com.weather.service1.model;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.zip.GZIPInputStream;

/**
 * GeoJSON nén sẵn trong classpath (không phải JSON trả về), BoundaryController trả trực tiếp: bản gzip + hash.
 * ETag của bản gzip và bản giải nén khác nhau (hậu tố "-gz"). Nạp bởi {@link com.weather.service1.repository.GeoResourceRepository}.
 */
public record GeoJsonResource(byte[] gzip, String hash) {

    public String etagGzip() {
        return "\"" + hash + "-gz\"";
    }

    public String etagIdentity() {
        return "\"" + hash + "\"";
    }

    public InputStream openDecompressed() {
        try {
            return new GZIPInputStream(new ByteArrayInputStream(gzip), 64 * 1024);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public byte[] decompress() {
        try (InputStream in = openDecompressed()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
