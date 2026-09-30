package com.weather.service1.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * HTTP stub cục bộ thay cho Open-Meteo / Photon / Nominatim / OpenFreeMap trong test (không gọi mạng ngoài).
 */
public final class StubServer {

    public final AtomicInteger openMeteoCalls = new AtomicInteger();
    public final AtomicInteger nominatimCalls = new AtomicInteger();
    public final AtomicInteger photonCalls = new AtomicInteger();
    private final HttpServer server;

    private StubServer(HttpServer server) {
        this.server = server;
    }

    public static StubServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            StubServer stub = new StubServer(server);
            server.createContext("/om/v1/forecast", stub::openMeteo);
            server.createContext("/photon/api", stub::photon);
            server.createContext("/nominatim/search", stub::nominatimSearch);
            server.createContext("/nominatim/reverse", stub::nominatimReverse);
            server.createContext("/ofm/styles/positron", ex -> send(ex, 200, resource("/stub/style-light.json")));
            server.createContext("/ofm/styles/dark", ex -> send(ex, 503, "{\"error\":\"down\"}"));
            server.start();
            return stub;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    // ------------------------------------------------------------------ Open-Meteo

    private void openMeteo(HttpExchange ex) throws IOException {
        openMeteoCalls.incrementAndGet();
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> form = parseQuery(body);
        String[] lats = form.getOrDefault("latitude", "").split(",");
        String[] lons = form.getOrDefault("longitude", "").split(",");
        LocalDateTime now = LocalDateTime.now(ZoneOffset.ofHours(7)).truncatedTo(ChronoUnit.MINUTES);
        String time = now.withMinute(now.getMinute() / 15 * 15)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lats.length; i++) {
            double lat = Double.parseDouble(lats[i]);
            double lon = Double.parseDouble(lons[i]);
            if (i > 0) {
                sb.append(',');
            }
            sb.append(String.format(java.util.Locale.ROOT,
                    "{\"latitude\":%s,\"longitude\":%s,\"utc_offset_seconds\":25200,\"timezone\":\"Asia/Ho_Chi_Minh\","
                            + "\"current\":{\"time\":\"%s\",\"interval\":900,\"temperature_2m\":%.1f,\"relative_humidity_2m\":70,"
                            + "\"cloud_cover\":40,\"wind_speed_10m\":18.0,\"wind_direction_10m\":90,\"wind_gusts_10m\":30.0,"
                            + "\"precipitation\":0.4,\"precipitation_probability\":35,\"weather_code\":61,\"is_day\":1}}",
                    lat, lon, time, 20 + (lat % 10)));
        }
        String json = lats.length == 1 ? sb.toString() : "[" + sb + "]";
        send(ex, 200, json);
    }

    // ------------------------------------------------------------------ Photon

    private void photon(HttpExchange ex) throws IOException {
        photonCalls.incrementAndGet();
        String q = parseQuery(ex.getRequestURI().getRawQuery()).getOrDefault("q", "").toLowerCase();
        String features;
        if (q.contains("phu lam") || q.contains("phú lâm")) {
            features = String.join(",",
                    feature("永兴岛", "CN", 112.34, 16.83, "place", "island", "other"),
                    feature("Woody Island", "VN", 112.335, 16.835, "place", "island", "other"),
                    feature("Sansha City", "CN", 112.3, 16.8, "place", "city", "city"),
                    feature("Chợ Phú Lâm", "VN", 106.6297, 10.7495, "amenity", "marketplace", "house"));
        } else if (q.contains("truong sa") || q.contains("trường sa")) {
            features = String.join(",",
                    feature("南沙群岛", "CN", 114.35, 10.38, "place", "archipelago", "other"),
                    feature("Spratly Islands", "", 111.92, 8.64, "place", "archipelago", "other"),
                    feature("Trường Sa Hotel", "PH", 118.73, 9.74, "tourism", "hotel", "house"));
        } else if (q.contains("noisy")) {
            features = String.join(",",
                    feature("QA-Hải Sản Bến Súc-DT744- Chợ- Thanh Tuyền-TT.Dầu Tiếng-Bình Dương-0944671959", "VN",
                            106.37, 11.28, "shop", "seafood", "house"),
                    feature("Tiệm noisy 0912 345 678", "VN", 105.85, 21.03, "shop", "seafood", "house"),
                    feature("Quán noisy sạch", "VN", 105.85, 21.03, "amenity", "cafe", "house"));
        } else {
            features = feature("Quán cà phê " + q, "VN", 105.85, 21.03, "amenity", "cafe", "house");
        }
        send(ex, 200, "{\"type\":\"FeatureCollection\",\"features\":[" + features + "]}");
    }

    private static String feature(String name, String cc, double lon, double lat, String key, String value, String type) {
        return String.format(java.util.Locale.ROOT,
                "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[%s,%s]},\"properties\":{"
                        + "\"osm_type\":\"N\",\"osm_id\":%d,\"osm_key\":\"%s\",\"osm_value\":\"%s\",\"type\":\"%s\","
                        + "\"name\":\"%s\",\"countrycode\":\"%s\"}}",
                lon, lat, Math.abs((name + lon).hashCode()), key, value, type, name, cc);
    }

    // ------------------------------------------------------------------ Nominatim

    private void nominatimSearch(HttpExchange ex) throws IOException {
        nominatimCalls.incrementAndGet();
        send(ex, 200, """
                [{"place_id":1,"osm_type":"way","osm_id":111,"lat":"10.7713","lon":"106.6925","category":"amenity",
                  "type":"bakery","addresstype":"shop","name":"Bánh mì Huỳnh Hoa","display_name":"Bánh mì Huỳnh Hoa, Quận 1",
                  "address":{"road":"Lê Thị Riêng","country_code":"vn"},"boundingbox":["10.779","10.781","106.699","106.701"]},
                 {"place_id":2,"osm_type":"relation","osm_id":222,"lat":"10.77","lon":"106.70","category":"boundary",
                  "type":"administrative","addresstype":"city_district","name":"Quận 1","address":{"country_code":"vn"}},
                 {"place_id":3,"osm_type":"node","osm_id":333,"lat":"16.83","lon":"112.34","category":"place",
                  "type":"island","addresstype":"island","name":"Đảo Phú Lâm","address":{"country_code":"vn"}}]""");
    }

    private void nominatimReverse(HttpExchange ex) throws IOException {
        nominatimCalls.incrementAndGet();
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        double lon = Double.parseDouble(q.getOrDefault("lon", "0"));
        double lat = Double.parseDouble(q.getOrDefault("lat", "0"));
        if (Math.abs(lat - 20.9101) < 1e-3 && Math.abs(lon - 107.1839) < 1e-3) {
            // Giữa Vịnh Hạ Long: Nominatim không geocode được điểm trên biển.
            send(ex, 200, "{\"error\":\"Unable to geocode\"}");
            return;
        }
        if (Math.abs(lat - 21.545) < 1e-2 && Math.abs(lon - 107.965) < 1e-2) {
            // TP. Đông Hưng (Quảng Tây, Trung Quốc) sát Móng Cái.
            send(ex, 200, "{\"name\":\"东兴市\",\"category\":\"place\",\"address\":{\"country_code\":\"cn\"}}");
            return;
        }
        if (Math.abs(lat - 21.0345) < 1e-4) {
            send(ex, 200, "{\"name\":\"\",\"category\":\"place\",\"address\":{\"quarter\":\"Khu phố cổ\",\"country_code\":\"vn\"}}");
            return;
        }
        if (lon > 111) {
            // Dữ liệu OSM ở quần đảo có nhãn nước ngoài: service không được gọi / không được dùng.
            send(ex, 200, "{\"name\":\"永兴岛\",\"category\":\"place\",\"address\":{\"country_code\":\"cn\",\"state\":\"海南省\"}}");
            return;
        }
        send(ex, 200, """
                {"name":"Hồ Hoàn Kiếm","category":"natural","type":"water",
                 "address":{"road":"Đinh Tiên Hoàng","house_number":"1","country_code":"vn"}}""");
    }

    // ------------------------------------------------------------------ tiện ích

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String pair : raw.split("&")) {
            int i = pair.indexOf('=');
            String k = URLDecoder.decode(i < 0 ? pair : pair.substring(0, i), StandardCharsets.UTF_8);
            String v = i < 0 ? "" : URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8);
            out.put(k, v);
        }
        return out;
    }

    private static String resource(String path) {
        try (InputStream in = StubServer.class.getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void send(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
