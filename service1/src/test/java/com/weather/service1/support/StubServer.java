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
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/**
 * HTTP stub cục bộ thay cho Open-Meteo (forecast, Air Quality, Marine, Flood) / GDACS / Photon / Nominatim / OpenFreeMap và
 * service2 (GET /api/v1/forecast/hourly) trong test (không gọi mạng ngoài). Phản hồi dự báo lưới / biển / lũ / bão ở
 * {@link HazardStub}.
 */
public final class StubServer {

    public final AtomicInteger openMeteoCalls = new AtomicInteger();
    /** Số request dự báo theo giờ (form có tham số hourly). */
    public final AtomicInteger openMeteoHourlyCalls = new AtomicInteger();
    /** Form của request dự báo theo giờ gần nhất. */
    public volatile Map<String, String> lastHourlyForm = Map.of();
    public final AtomicInteger nominatimCalls = new AtomicInteger();
    public final AtomicInteger photonCalls = new AtomicInteger();
    /** Số request dự báo theo giờ tới service2 và các locationId đã hỏi. */
    public final AtomicInteger service2Calls = new AtomicInteger();
    public final Set<String> service2Locations = ConcurrentHashMap.newKeySet();
    public volatile Map<String, String> lastService2Query = Map.of();
    /** true: service2 trả 503 (mô phỏng service2 lỗi). */
    public volatile boolean service2Down = false;
    /** generatedAt mà service2 trả. */
    public volatile Instant service2GeneratedAt = Instant.now().truncatedTo(ChronoUnit.HOURS);
    /** Kịch bản theo mã tỉnh: sửa chỉ số (đơn vị service2) theo giờ VN của mốc. */
    public final Map<String, BiConsumer<LocalDateTime, Map<String, Object>>> service2Scenarios = new ConcurrentHashMap<>();
    /** Số request Open-Meteo Air Quality và query của request gần nhất. */
    public final AtomicInteger airQualityCalls = new AtomicInteger();
    public volatile Map<String, String> lastAirQualityQuery = Map.of();
    /** true: Open-Meteo Air Quality trả 503 (mô phỏng nguồn lỗi). */
    public volatile boolean airQualityDown = false;
    /** Số request Open-Meteo Marine và form của request gần nhất. */
    public final AtomicInteger marineCalls = new AtomicInteger();
    public volatile Map<String, String> lastMarineForm = Map.of();
    /** Số request Open-Meteo Flood (dự báo / lịch sử) và query gần nhất. */
    public final AtomicInteger floodCalls = new AtomicInteger();
    public final AtomicInteger floodHistoryCalls = new AtomicInteger();
    public volatile Map<String, String> lastFloodQuery = Map.of();
    /** Số request GDACS (event list / đường đi) và query event list gần nhất. */
    public final AtomicInteger gdacsEventCalls = new AtomicInteger();
    public final AtomicInteger gdacsTrackCalls = new AtomicInteger();
    public volatile Map<String, String> lastGdacsQuery = Map.of();
    /** true: GDACS trả 204 (không có sự kiện nào). */
    public volatile boolean gdacsEmpty = false;
    /** Google OAuth2 (đổi JWT lấy access token): số lần gọi và form gần nhất. */
    public final AtomicInteger oauthCalls = new AtomicInteger();
    public volatile Map<String, String> lastOauthForm = Map.of();
    /** FCM messages:send: body + header Authorization của từng request; token bắt đầu "bad-" -> 404 UNREGISTERED. */
    public final java.util.List<String> fcmBodies = new java.util.concurrent.CopyOnWriteArrayList<>();
    public final java.util.List<String> fcmAuthorizations = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final HttpServer server;

    private StubServer(HttpServer server) {
        this.server = server;
    }

    /** RSS tin thời tiết theo đường dẫn con của /news/ (vd. "voh"), do test đặt. Không có -> 404. */
    public final Map<String, String> newsFeeds = new ConcurrentHashMap<>();

    public static StubServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            StubServer stub = new StubServer(server);
            server.createContext("/om/v1/forecast", stub::openMeteo);
            server.createContext("/aq/v1/air-quality", stub::airQuality);
            server.createContext("/photon/api", stub::photon);
            server.createContext("/nominatim/search", stub::nominatimSearch);
            server.createContext("/nominatim/reverse", stub::nominatimReverse);
            server.createContext("/api/v1/forecast/hourly", stub::service2Hourly);
            server.createContext("/marine/v1/marine", stub::marine);
            server.createContext("/flood/v1/flood", stub::flood);
            server.createContext("/gdacs/events", stub::gdacsEvents);
            server.createContext("/gdacs/track/", stub::gdacsTrack);
            server.createContext("/ofm/styles/positron", ex -> send(ex, 200, resource("/stub/style-light.json")));
            server.createContext("/ofm/styles/dark", ex -> send(ex, 503, "{\"error\":\"down\"}"));
            server.createContext("/oauth2/token", stub::oauthToken);
            server.createContext("/fcm/", stub::fcmSend);
            server.createContext("/news/", stub::newsFeed);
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
        if (form.containsKey("hourly")) {
            openMeteoHourly(ex, form, lats);
            return;
        }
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

    /**
     * Dự báo theo giờ như Open-Meteo: past_hours giờ trước giờ hiện tại (giờ VN) + forecast_hours giờ tới, 16 biến của dự báo
     * lưới (giá trị ở {@link HazardStub#hourly}).
     */
    private void openMeteoHourly(HttpExchange ex, Map<String, String> form, String[] lats) throws IOException {
        openMeteoHourlyCalls.incrementAndGet();
        lastHourlyForm = Map.copyOf(form);
        send(ex, 200, HazardStub.hourly(form, lats, form.getOrDefault("longitude", "").split(",")));
    }

    // ------------------------------------------------------------------ Open-Meteo Marine / Flood, GDACS

    private void marine(HttpExchange ex) throws IOException {
        marineCalls.incrementAndGet();
        Map<String, String> form = parseQuery(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        lastMarineForm = Map.copyOf(form);
        send(ex, 200, HazardStub.marine(form));
    }

    private void flood(HttpExchange ex) throws IOException {
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        lastFloodQuery = Map.copyOf(q);
        (q.containsKey("start_date") ? floodHistoryCalls : floodCalls).incrementAndGet();
        send(ex, 200, HazardStub.flood(q));
    }

    private void gdacsEvents(HttpExchange ex) throws IOException {
        gdacsEventCalls.incrementAndGet();
        lastGdacsQuery = Map.copyOf(parseQuery(ex.getRequestURI().getRawQuery()));
        if (gdacsEmpty) {
            ex.sendResponseHeaders(204, -1);
            ex.close();
            return;
        }
        send(ex, 200, HazardStub.events());
    }

    /** /gdacs/track/&lt;eventId&gt;/geojson_&lt;eventId&gt;_&lt;episode&gt;.geojson; lượt không có -> 403 như GDACS. */
    private void gdacsTrack(HttpExchange ex) throws IOException {
        gdacsTrackCalls.incrementAndGet();
        String[] parts = ex.getRequestURI().getPath().split("/");
        String body = parts.length >= 4 ? HazardStub.track(parts[3]) : null;
        if (body == null) {
            send(ex, 403, "{}");
            return;
        }
        send(ex, 200, body);
    }

    private static String repeat(String value, int times) {
        return String.join(",", java.util.Collections.nCopies(times, value));
    }

    // ------------------------------------------------------------------ Open-Meteo Air Quality

    /** US AQI của các giờ 1..11 (sau giờ hiện tại): hai phía mọi ngưỡng mức; giờ 0 = 87, từ giờ 12 = 42. */
    public static final int[] AQI_STEPS = {50, 51, 100, 101, 150, 151, 200, 201, 300, 301, 500};

    /**
     * Như Open-Meteo Air Quality API (GET, một điểm): forecast_hours giờ từ giờ hiện tại (giờ VN), mỗi biến một mảng; hai giờ cuối
     * toàn null (ngoài khung dự báo CAMS). Nồng độ như ví dụ của spec (PM2.5 28,4, PM10 41, O₃ 52,1, NO₂ 18,3, SO₂ 6,2,
     * CO 410, bụi 3,1 µg/m³). Chỉ số thành phần: PM2.5 = us_aqi, O₃ = 35, các chất khác thấp hơn; điểm có vĩ độ &lt; 15 (miền
     * Nam) thì O₃ = us_aqi + 5 (O₃ chi phối).
     */
    private void airQuality(HttpExchange ex) throws IOException {
        airQualityCalls.incrementAndGet();
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        lastAirQualityQuery = Map.copyOf(q);
        if (airQualityDown) {
            send(ex, 503, "{\"error\":true,\"reason\":\"down\"}");
            return;
        }
        int hours = Integer.parseInt(q.getOrDefault("forecast_hours", "24"));
        double lat = Double.parseDouble(q.getOrDefault("latitude", "0"));
        LocalDateTime start = LocalDateTime.now(ZoneOffset.ofHours(7)).truncatedTo(ChronoUnit.HOURS);
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
        Map<String, StringBuilder> vars = new LinkedHashMap<>();
        for (String v : q.getOrDefault("hourly", "").split(",")) {
            vars.put(v, new StringBuilder());
        }
        StringBuilder time = new StringBuilder();
        for (int h = 0; h < hours; h++) {
            String sep = h == 0 ? "" : ",";
            time.append(sep).append('"').append(start.plusHours(h).format(fmt)).append('"');
            boolean empty = h >= hours - 2;
            int aqi = h == 0 ? 87 : h <= AQI_STEPS.length ? AQI_STEPS[h - 1] : 42;
            for (Map.Entry<String, StringBuilder> e : vars.entrySet()) {
                e.getValue().append(sep).append(empty ? "null" : airQualityValue(e.getKey(), aqi, h, lat));
            }
        }
        StringBuilder hourly = new StringBuilder("\"time\":[").append(time).append(']');
        vars.forEach((k, v) -> hourly.append(",\"").append(k).append("\":[").append(v).append(']'));
        send(ex, 200, "{\"latitude\":" + lat + ",\"longitude\":" + q.getOrDefault("longitude", "0")
                + ",\"generationtime_ms\":0.5,\"utc_offset_seconds\":25200,\"timezone\":\"Asia/Ho_Chi_Minh\","
                + "\"timezone_abbreviation\":\"GMT+7\",\"elevation\":19.0,\"hourly\":{" + hourly + "}}");
    }

    private static String airQualityValue(String variable, int aqi, int hour, double lat) {
        return switch (variable) {
            case "us_aqi", "us_aqi_pm2_5" -> String.valueOf(aqi);
            case "us_aqi_ozone" -> String.valueOf(lat < 15 ? aqi + 5 : 35);
            case "us_aqi_pm10" -> "40";
            case "us_aqi_nitrogen_dioxide" -> "15";
            case "us_aqi_sulphur_dioxide" -> "8";
            case "us_aqi_carbon_monoxide" -> "5";
            case "pm2_5" -> "28.4";
            case "pm10" -> "41.0";
            case "ozone" -> "52.1";
            case "nitrogen_dioxide" -> "18.3";
            case "sulphur_dioxide" -> "6.2";
            case "carbon_monoxide" -> "410.0";
            case "dust" -> "3.1";
            case "uv_index" -> hour == 0 ? "0.0" : "4.35";
            default -> "null";
        };
    }

    // ------------------------------------------------------------------ service2

    /**
     * Như service2 (không truyền date): {@code hours} mốc từ giờ hiện tại (giờ VN), envelope ApiResponse, đơn vị service2 (gió m/s,
     * xác suất mưa 0–1), không có dewPoint / windGusts. Chỉ số nền không vượt ngưỡng nào: 28 °C, độ ẩm 70 %, khô (xác suất 0,1),
     * gió 2,8 m/s, tầm nhìn 20 km.
     */
    private void service2Hourly(HttpExchange ex) throws IOException {
        service2Calls.incrementAndGet();
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        lastService2Query = Map.copyOf(q);
        String location = q.getOrDefault("locationId", "");
        service2Locations.add(location);
        if (service2Down) {
            send(ex, 503, "{\"success\":false,\"code\":\"error.internal\",\"message\":\"down\"}");
            return;
        }
        int hours = Integer.parseInt(q.getOrDefault("hours", "24"));
        ZoneOffset vn = ZoneOffset.ofHours(7);
        LocalDateTime start = LocalDateTime.now(vn).truncatedTo(ChronoUnit.HOURS);
        BiConsumer<LocalDateTime, Map<String, Object>> tweak = service2Scenarios.get(location);
        StringBuilder items = new StringBuilder();
        for (int h = 0; h < hours; h++) {
            LocalDateTime t = start.plusHours(h);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("time", "\"" + t.atOffset(vn).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME) + "\"");
            m.put("temperature", 28.0);
            m.put("feelsLike", 31.0);
            m.put("humidity", 70.0);
            m.put("precipitationMm", 0.0);
            m.put("precipitationProbability", 0.1);
            m.put("windSpeed", 2.8);
            m.put("visibility", 20000.0);
            m.put("isCurrent", h == 0);
            if (tweak != null) {
                tweak.accept(t, m);
            }
            StringBuilder item = new StringBuilder("{");
            m.forEach((k, v) -> item.append(item.length() > 1 ? "," : "").append('"').append(k).append("\":").append(v));
            items.append(h > 0 ? "," : "").append(item).append('}');
        }
        String generated = service2GeneratedAt.atOffset(vn).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        send(ex, 200, "{\"success\":true,\"message\":\"OK\",\"data\":{\"locationId\":\"" + location
                + "\",\"timezone\":\"Asia/Ho_Chi_Minh\",\"generatedAt\":\"" + generated + "\",\"source\":\"OPEN_METEO\","
                + "\"items\":[" + items + "],\"meta\":{\"requestedHours\":" + hours + ",\"returnedHours\":" + hours
                + ",\"warnings\":[]}}}");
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
        if (Math.abs(lat - 20.9101) < 1e-3 && Math.abs(lon - 107.1839) < 1e-3 || isSeaPoint(lat, lon)) {
            // Giữa Vịnh Hạ Long / các điểm biển khác: Nominatim không geocode được điểm trên biển (không trả quốc gia).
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

    /** Điểm trên biển dùng trong test reverse (lat, lon). */
    private static final double[][] SEA_POINTS = {
            {10.45, 104.30},  // ngoài khơi Hà Tiên, sát bờ Kep (Campuchia)
            {21.45, 108.20},  // Vịnh Bắc Bộ phía đông Móng Cái, sát Phòng Thành Cảng (Trung Quốc)
            {10.36, 104.44},  // biển ngay ngoài TP. Hà Tiên
            {20.95, 107.80},  // ngoài khơi Cô Tô
            {20.10, 107.75},  // ngoài khơi Bạch Long Vĩ
            {8.60, 106.70},   // ngoài khơi Côn Đảo
    };

    private static boolean isSeaPoint(double lat, double lon) {
        for (double[] p : SEA_POINTS) {
            if (Math.abs(lat - p[0]) < 1e-4 && Math.abs(lon - p[1]) < 1e-4) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ Google OAuth2 / FCM

    private void oauthToken(HttpExchange ex) throws IOException {
        oauthCalls.incrementAndGet();
        lastOauthForm = Map.copyOf(parseQuery(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
        send(ex, 200, "{\"access_token\":\"stub-access-token\",\"expires_in\":3600,\"token_type\":\"Bearer\"}");
    }

    private void fcmSend(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        fcmBodies.add(body);
        fcmAuthorizations.add(String.valueOf(ex.getRequestHeaders().getFirst("Authorization")));
        if (body.contains("\"token\":\"bad-")) {
            send(ex, 404, "{\"error\":{\"code\":404,\"message\":\"Requested entity was not found.\",\"status\":\"NOT_FOUND\","
                    + "\"details\":[{\"@type\":\"type.googleapis.com/google.firebase.fcm.v1.FcmError\",\"errorCode\":\"UNREGISTERED\"}]}}");
            return;
        }
        send(ex, 200, "{\"name\":\"projects/wt-test/messages/1\"}");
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

    private void newsFeed(HttpExchange ex) throws IOException {
        String body = newsFeeds.get(ex.getRequestURI().getPath().substring("/news/".length()));
        if (body == null) {
            send(ex, 404, "not found");
        } else {
            send(ex, 200, body);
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
