package com.weather.service1.util;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.PrecisionModel;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

/**
 * Chuyển GeoJSON (Jackson) sang hình học JTS (Polygon / MultiPolygon / Point), đọc tài nguyên .gz
 * và đọc tuần tự FeatureCollection.
 */
public final class GeoJsonUtils {

    public static final GeometryFactory FACTORY = new GeometryFactory(new PrecisionModel(), 4326);

    private GeoJsonUtils() {
    }

    public static Geometry toJts(JsonNode geometry) {
        String type = geometry.path("type").asText();
        JsonNode coords = geometry.path("coordinates");
        return switch (type) {
            case "Point" -> FACTORY.createPoint(coordinate(coords));
            case "Polygon" -> polygon(coords);
            case "MultiPolygon" -> {
                Polygon[] polygons = new Polygon[coords.size()];
                for (int i = 0; i < coords.size(); i++) {
                    polygons[i] = polygon(coords.get(i));
                }
                yield FACTORY.createMultiPolygon(polygons);
            }
            default -> throw new IllegalArgumentException("Kiểu hình học không hỗ trợ: " + type);
        };
    }

    public static org.locationtech.jts.geom.Point point(double lon, double lat) {
        return FACTORY.createPoint(new Coordinate(lon, lat));
    }

    /** Mở tài nguyên, tự giải nén nếu tên kết thúc bằng .gz. */
    public static InputStream open(org.springframework.core.io.Resource resource) {
        try {
            InputStream in = resource.getInputStream();
            String name = resource.getFilename();
            return name != null && name.endsWith(".gz") ? new GZIPInputStream(in, 64 * 1024) : in;
        } catch (IOException e) {
            throw new UncheckedIOException("Không đọc được tài nguyên " + resource, e);
        }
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

    /** Mảng số (bbox [minLon, minLat, maxLon, maxLat]...) sang danh sách theo dạng GeoJSON; null -> null. */
    public static List<Double> toList(double[] values) {
        return values == null ? null : Arrays.stream(values).boxed().toList();
    }

    private static Polygon polygon(JsonNode rings) {
        LinearRing shell = ring(rings.get(0));
        LinearRing[] holes = new LinearRing[Math.max(0, rings.size() - 1)];
        for (int i = 1; i < rings.size(); i++) {
            holes[i - 1] = ring(rings.get(i));
        }
        return FACTORY.createPolygon(shell, holes);
    }

    private static LinearRing ring(JsonNode points) {
        Coordinate[] cs = new Coordinate[points.size()];
        for (int i = 0; i < points.size(); i++) {
            cs[i] = coordinate(points.get(i));
        }
        if (cs.length > 0 && !cs[0].equals2D(cs[cs.length - 1])) {
            Coordinate[] closed = new Coordinate[cs.length + 1];
            System.arraycopy(cs, 0, closed, 0, cs.length);
            closed[cs.length] = cs[0];
            cs = closed;
        }
        return FACTORY.createLinearRing(cs);
    }

    private static Coordinate coordinate(JsonNode pair) {
        return new Coordinate(pair.get(0).asDouble(), pair.get(1).asDouble());
    }
}
