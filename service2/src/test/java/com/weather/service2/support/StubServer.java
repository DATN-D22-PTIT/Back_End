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
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** HTTP stub cục bộ thay cho Open-Meteo (forecast + archive) trong test, không gọi mạng ngoài. */
public final class StubServer {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    public final AtomicInteger forecastCalls = new AtomicInteger();
    public final AtomicInteger archiveCalls = new AtomicInteger();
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
        if (fail) {
            send(ex, 503, "{\"error\":true,\"reason\":\"stub down\"}");
            return;
        }
        LocalDate today = LocalDate.now(ZONE);
        int days = 10;
        int hours = days * 24;
        StringBuilder times = new StringBuilder();
        for (int i = 0; i < hours; i++) {
            if (i > 0) {
                times.append(',');
            }
            times.append('"').append(today.plusDays(i / 24).atTime(i % 24, 0)).append('"');
        }
        String body = "{\"utc_offset_seconds\":25200,\"timezone\":\"Asia/Ho_Chi_Minh\","
                + "\"hourly\":{\"time\":[" + times + "],"
                + "\"temperature_2m\":" + arr(hours, i -> String.valueOf(20 + i % 8)) + ","
                + "\"apparent_temperature\":" + arr(hours, i -> String.valueOf(21 + i % 8)) + ","
                + "\"relative_humidity_2m\":" + arr(hours, i -> "70") + ","
                + "\"precipitation\":" + arr(hours, i -> "0.2") + ","
                + "\"precipitation_probability\":" + arr(hours, i -> "40") + ","
                + "\"cloud_cover\":" + arr(hours, i -> "50") + ","
                + "\"wind_speed_10m\":" + arr(hours, i -> "5.0") + ","
                + "\"wind_direction_10m\":" + arr(hours, i -> "90") + ","
                + "\"wind_gusts_10m\":" + arr(hours, i -> "9.0") + ","
                + "\"surface_pressure\":" + arr(hours, i -> "1010.0") + ","
                + "\"uv_index\":" + arr(hours, i -> "4.0") + ","
                + "\"visibility\":" + arr(hours, i -> "10000.0") + ","
                + "\"weather_code\":" + arr(hours, i -> "61") + ","
                + "\"is_day\":" + arr(hours, i -> "1") + "},"
                + "\"daily\":{\"time\":" + dayArrays(days, today) + ","
                + "\"weather_code\":" + arr(days, i -> "61") + ","
                + "\"temperature_2m_max\":" + arr(days, i -> String.valueOf(30 + i % 3)) + ","
                + "\"temperature_2m_min\":" + arr(days, i -> String.valueOf(20 - i % 3)) + ","
                + "\"precipitation_probability_max\":" + arr(days, i -> "55") + ","
                + "\"precipitation_sum\":" + arr(days, i -> "3.0") + ","
                + "\"relative_humidity_2m_mean\":" + arr(days, i -> "68") + ","
                + "\"wind_speed_10m_max\":" + arr(days, i -> "8.0") + ","
                + "\"wind_direction_10m_dominant\":" + arr(days, i -> "80") + ","
                + "\"uv_index_max\":" + arr(days, i -> "7.0") + "}}";
        send(ex, 200, body);
    }

    private void archive(HttpExchange ex) throws IOException {
        archiveCalls.incrementAndGet();
        if (fail) {
            send(ex, 503, "{\"error\":true,\"reason\":\"stub down\"}");
            return;
        }
        Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
        LocalDate start = LocalDate.parse(q.getOrDefault("start_date", LocalDate.now(ZONE).toString()));
        LocalDate end = LocalDate.parse(q.getOrDefault("end_date", LocalDate.now(ZONE).toString()));
        int days = (int) (end.toEpochDay() - start.toEpochDay()) + 1;
        int hours = Math.max(1, days) * 24;
        StringBuilder times = new StringBuilder();
        for (int i = 0; i < hours; i++) {
            if (i > 0) {
                times.append(',');
            }
            times.append('"').append(start.plusDays(i / 24).atTime(i % 24, 0)).append('"');
        }
        String body = "{\"utc_offset_seconds\":25200,\"timezone\":\"Asia/Ho_Chi_Minh\","
                + "\"hourly\":{\"time\":[" + times + "],"
                + "\"temperature_2m\":" + arr(hours, i -> String.valueOf(25 + i % 5)) + ","
                + "\"apparent_temperature\":" + arr(hours, i -> String.valueOf(26 + i % 5)) + ","
                + "\"relative_humidity_2m\":" + arr(hours, i -> "75") + ","
                + "\"precipitation\":" + arr(hours, i -> "1.0") + ","
                + "\"precipitation_probability\":" + arr(hours, i -> "60") + ","
                + "\"cloud_cover\":" + arr(hours, i -> "60") + ","
                + "\"wind_speed_10m\":" + arr(hours, i -> "4.0") + ","
                + "\"wind_direction_10m\":" + arr(hours, i -> "100") + ","
                + "\"wind_gusts_10m\":" + arr(hours, i -> "7.0") + ","
                + "\"surface_pressure\":" + arr(hours, i -> "1008.0") + ","
                + "\"uv_index\":" + arr(hours, i -> "3.0") + ","
                + "\"visibility\":" + arr(hours, i -> "9000.0") + ","
                + "\"weather_code\":" + arr(hours, i -> "3") + ","
                + "\"is_day\":" + arr(hours, i -> "1") + "}}";
        send(ex, 200, body);
    }

    @FunctionalInterface
    private interface Value {
        String get(int i);
    }

    private static String arr(int n, Value v) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v.get(i));
        }
        return sb.append(']').toString();
    }

    private static String dayArrays(int days, LocalDate today) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < days; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(today.plusDays(i)).append('"');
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
