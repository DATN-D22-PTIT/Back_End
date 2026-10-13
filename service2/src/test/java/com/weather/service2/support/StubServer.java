package com.weather.service2.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

/**
 * HTTP stub cục bộ thay cho Open-Meteo (forecast + archive) trong test, không gọi mạng ngoài. Chỉ trả các biến có trong
 * tham số hourly / daily của request (như Open-Meteo); biến lạ -> 400 như nguồn thật. Mỗi biến một giá trị riêng để test
 * phát hiện ánh xạ nhầm (vd. pressure lấy surface_pressure thay vì pressure_msl). Với i = chỉ số giờ từ 00:00 hôm nay,
 * h = i % 24 (giờ trong ngày):
 * <ul>
 *     <li>forecast: nhiệt độ 20 + i % 8, điểm sương 15 + i % 8 (chân mây 625 m), độ ẩm 60 + h, gió 2 + 0,25·h m/s,
 *     áp suất mực biển 1012 + 0,5·h, áp suất mặt đất 1010, tầm nhìn 10000 − 100·h, CAPE 200·h, mưa 0,4 / mưa rào 0,2 /
 *     tổng 0,6 mm, xác suất mưa 40 %, mã 61; các biến khác hằng số ({@link #HOURLY}).</li>
 *     <li>archive: nhiệt độ 25 + i % 5, áp suất mực biển 1011, áp suất mặt đất 1008; visibility / uv_index /
 *     precipitation_probability trả null như Archive thật.</li>
 * </ul>
 */
public final class StubServer {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Giá trị biến giờ của /forecast theo chỉ số giờ i (tính từ 00:00 hôm nay). */
    public static final Map<String, IntFunction<String>> HOURLY = new LinkedHashMap<>();
    /** Giá trị biến ngày của /forecast theo chỉ số ngày i (0 = hôm nay); sunrise / sunset dựng riêng. */
    public static final Map<String, IntFunction<String>> DAILY = new LinkedHashMap<>();
    /** Giá trị biến giờ của /archive theo chỉ số giờ i (tính từ start_date). */
    public static final Map<String, IntFunction<String>> ARCHIVE = new LinkedHashMap<>();
    /** Biến Archive chấp nhận nhưng không có số liệu (trả toàn null). */
    private static final Set<String> ARCHIVE_NULL = Set.of("visibility", "uv_index", "precipitation_probability");

    static {
        HOURLY.put("temperature_2m", i -> String.valueOf(20 + i % 8));
        HOURLY.put("apparent_temperature", i -> String.valueOf(21 + i % 8));
        HOURLY.put("relative_humidity_2m", i -> String.valueOf(60 + i % 24));
        HOURLY.put("dew_point_2m", i -> String.valueOf(15 + i % 8));
        HOURLY.put("wet_bulb_temperature_2m", i -> "17.5");
        HOURLY.put("precipitation", i -> "0.6");
        HOURLY.put("rain", i -> "0.4");
        HOURLY.put("showers", i -> "0.2");
        HOURLY.put("snowfall", i -> "0.0");
        HOURLY.put("precipitation_probability", i -> "40");
        HOURLY.put("weather_code", i -> "61");
        HOURLY.put("is_day", i -> i % 24 >= 6 && i % 24 < 18 ? "1" : "0");
        HOURLY.put("pressure_msl", i -> String.valueOf(1012 + 0.5 * (i % 24)));
        HOURLY.put("surface_pressure", i -> "1010.0");
        HOURLY.put("cloud_cover", i -> "50");
        HOURLY.put("cloud_cover_low", i -> "30");
        HOURLY.put("cloud_cover_mid", i -> "20");
        HOURLY.put("cloud_cover_high", i -> "10");
        HOURLY.put("visibility", i -> String.valueOf(10000 - 100 * (i % 24)));
        HOURLY.put("wind_speed_10m", i -> String.valueOf(2 + 0.25 * (i % 24)));
        HOURLY.put("wind_direction_10m", i -> "90");
        HOURLY.put("wind_gusts_10m", i -> "9.0");
        HOURLY.put("wind_speed_100m", i -> "6.5");
        HOURLY.put("wind_direction_100m", i -> "95");
        HOURLY.put("cape", i -> String.valueOf(200 * (i % 24)));
        HOURLY.put("lifted_index", i -> "-1.0");
        HOURLY.put("convective_inhibition", i -> "12");
        HOURLY.put("freezing_level_height", i -> "4800");
        HOURLY.put("boundary_layer_height", i -> "650");
        HOURLY.put("total_column_integrated_water_vapour", i -> "45.5");
        HOURLY.put("uv_index", i -> "4.0");
        HOURLY.put("uv_index_clear_sky", i -> "5.0");
        HOURLY.put("sunshine_duration", i -> "1800");
        HOURLY.put("shortwave_radiation", i -> "300");
        HOURLY.put("direct_radiation", i -> "200");
        HOURLY.put("diffuse_radiation", i -> "100");
        HOURLY.put("et0_fao_evapotranspiration", i -> "0.15");
        HOURLY.put("vapour_pressure_deficit", i -> "0.8");
        HOURLY.put("soil_temperature_0cm", i -> "26.5");
        HOURLY.put("soil_moisture_0_to_1cm", i -> "0.31");
        HOURLY.put("soil_moisture_1_to_3cm", i -> "0.33");

        DAILY.put("weather_code", i -> "61");
        DAILY.put("temperature_2m_max", i -> String.valueOf(30 + i % 3));
        DAILY.put("temperature_2m_min", i -> String.valueOf(20 - i % 3));
        DAILY.put("temperature_2m_mean", i -> "25.0");
        DAILY.put("apparent_temperature_max", i -> "33.0");
        DAILY.put("apparent_temperature_min", i -> "22.0");
        DAILY.put("daylight_duration", i -> "42608.75");
        DAILY.put("sunshine_duration", i -> "30000.0");
        DAILY.put("uv_index_max", i -> "7.0");
        DAILY.put("uv_index_clear_sky_max", i -> "8.0");
        DAILY.put("precipitation_sum", i -> "3.0");
        DAILY.put("rain_sum", i -> "2.0");
        DAILY.put("showers_sum", i -> "1.0");
        DAILY.put("snowfall_sum", i -> "0.0");
        DAILY.put("precipitation_hours", i -> "5.0");
        DAILY.put("precipitation_probability_max", i -> "55");
        DAILY.put("wind_speed_10m_max", i -> "8.0");
        DAILY.put("wind_gusts_10m_max", i -> "12.5");
        DAILY.put("wind_direction_10m_dominant", i -> "80");
        DAILY.put("shortwave_radiation_sum", i -> "18.5");
        DAILY.put("et0_fao_evapotranspiration", i -> "3.6");

        ARCHIVE.put("temperature_2m", i -> String.valueOf(25 + i % 5));
        ARCHIVE.put("apparent_temperature", i -> String.valueOf(26 + i % 5));
        ARCHIVE.put("relative_humidity_2m", i -> "75");
        ARCHIVE.put("dew_point_2m", i -> "20.0");
        ARCHIVE.put("precipitation", i -> "1.0");
        ARCHIVE.put("rain", i -> "0.7");
        ARCHIVE.put("showers", i -> "0.3");
        ARCHIVE.put("weather_code", i -> "3");
        ARCHIVE.put("is_day", i -> "1");
        ARCHIVE.put("pressure_msl", i -> "1011.0");
        ARCHIVE.put("surface_pressure", i -> "1008.0");
        ARCHIVE.put("cloud_cover", i -> "60");
        ARCHIVE.put("cloud_cover_low", i -> "40");
        ARCHIVE.put("cloud_cover_mid", i -> "30");
        ARCHIVE.put("cloud_cover_high", i -> "20");
        ARCHIVE.put("wind_speed_10m", i -> "4.0");
        ARCHIVE.put("wind_direction_10m", i -> "100");
        ARCHIVE.put("wind_gusts_10m", i -> "7.0");
        ARCHIVE.put("shortwave_radiation", i -> "250");
        ARCHIVE.put("et0_fao_evapotranspiration", i -> "0.12");
    }

    public final AtomicInteger forecastCalls = new AtomicInteger();
    public final AtomicInteger archiveCalls = new AtomicInteger();
    /** Query (đã giải mã) của request forecast / archive gần nhất. */
    public volatile Map<String, String> lastForecastQuery = Map.of();
    public volatile Map<String, String> lastArchiveQuery = Map.of();
    /** Bật để stub trả 503 (mô phỏng nguồn Open-Meteo lỗi). */
    public volatile boolean fail = false;
    private final HttpServer server;

    private StubServer(HttpServer server) {
        this.server = server;
    }

    public static StubServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            StubServer stub = new StubServer(server);
            server.createContext("/om/v1/forecast", stub::forecast);
            server.createContext("/om/v1/archive", stub::archive);
            server.start();
            return stub;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void forecast(HttpExchange ex) throws IOException {
        forecastCalls.incrementAndGet();
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        lastForecastQuery = q;
        if (fail) {
            send(ex, 503, "{\"error\":true,\"reason\":\"stub down\"}");
            return;
        }
        List<String> hourlyVars = list(q.get("hourly"));
        List<String> dailyVars = list(q.get("daily"));
        String unknown = firstUnknown(hourlyVars, HOURLY.keySet(), Set.of());
        if (unknown == null) {
            unknown = firstUnknown(dailyVars, DAILY.keySet(), Set.of("sunrise", "sunset"));
        }
        if (unknown != null) {
            send(ex, 400, invalidVariable(unknown));
            return;
        }
        LocalDate today = LocalDate.now(ZONE);
        int days = Integer.parseInt(q.getOrDefault("forecast_days", "7"));
        int hours = days * 24;
        StringBuilder body = new StringBuilder("{\"utc_offset_seconds\":25200,\"timezone\":\"Asia/Ho_Chi_Minh\",")
                .append("\"hourly\":{\"time\":").append(hourTimes(today, hours));
        for (String v : hourlyVars) {
            body.append(",\"").append(v).append("\":").append(arr(hours, HOURLY.get(v)));
        }
        body.append("},\"daily\":{\"time\":").append(arr(days, i -> '"' + today.plusDays(i).toString() + '"'));
        for (String v : dailyVars) {
            IntFunction<String> value = switch (v) {
                case "sunrise" -> i -> '"' + today.plusDays(i).toString() + "T05:49\"";
                case "sunset" -> i -> '"' + today.plusDays(i).toString() + "T17:39\"";
                default -> DAILY.get(v);
            };
            body.append(",\"").append(v).append("\":").append(arr(days, value));
        }
        send(ex, 200, body.append("}}").toString());
    }

    private void archive(HttpExchange ex) throws IOException {
        archiveCalls.incrementAndGet();
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        lastArchiveQuery = q;
        if (fail) {
            send(ex, 503, "{\"error\":true,\"reason\":\"stub down\"}");
            return;
        }
        List<String> vars = list(q.get("hourly"));
        String unknown = firstUnknown(vars, ARCHIVE.keySet(), ARCHIVE_NULL);
        if (unknown != null) {
            send(ex, 400, invalidVariable(unknown));
            return;
        }
        LocalDate start = LocalDate.parse(q.getOrDefault("start_date", LocalDate.now(ZONE).toString()));
        LocalDate end = LocalDate.parse(q.getOrDefault("end_date", LocalDate.now(ZONE).toString()));
        int days = (int) (end.toEpochDay() - start.toEpochDay()) + 1;
        int hours = Math.max(1, days) * 24;
        StringBuilder body = new StringBuilder("{\"utc_offset_seconds\":25200,\"timezone\":\"Asia/Ho_Chi_Minh\",")
                .append("\"hourly\":{\"time\":").append(hourTimes(start, hours));
        for (String v : vars) {
            IntFunction<String> value = ARCHIVE_NULL.contains(v) ? i -> "null" : ARCHIVE.get(v);
            body.append(",\"").append(v).append("\":").append(arr(hours, value));
        }
        send(ex, 200, body.append("}}").toString());
    }

    private static String firstUnknown(List<String> vars, Set<String> known, Set<String> extra) {
        return vars.stream().filter(v -> !known.contains(v) && !extra.contains(v)).findFirst().orElse(null);
    }

    private static String invalidVariable(String name) {
        return "{\"error\":true,\"reason\":\"Cannot initialize WeatherVariable from invalid String value " + name + "\"}";
    }

    private static List<String> list(String csv) {
        return csv == null || csv.isBlank() ? List.of() : List.of(csv.split(","));
    }

    private static String hourTimes(LocalDate start, int hours) {
        return arr(hours, i -> '"' + start.plusDays(i / 24).atTime(i % 24, 0).toString() + '"');
    }

    private static String arr(int n, IntFunction<String> v) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v.apply(i));
        }
        return sb.append(']').toString();
    }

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

    private static void send(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
