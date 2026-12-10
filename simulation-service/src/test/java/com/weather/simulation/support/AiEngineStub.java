package com.weather.simulation.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ai-engine giả cho test (hợp đồng 2.3), không gọi mạng ngoài:
 * <ul>
 *     <li>GET /health: 200 {status, version, loadedModels} ({@link #loadedModelIds}); {@link #down} -> 503.</li>
 *     <li>POST /v1/simulate: mỗi giờ baseline -> temp = (baseline.temp hoặc 20) + temperature hiệu lực của tỉnh
 *     (global, ghi đè bởi các areas chứa tỉnh, area sau thắng - như ai-engine), humidity 70,
 *     precipitation 1.5, windSpeed 3, pressure 1010, cloudCover 40. Model không nạp / {@link #down} -> 503 model.unavailable.</li>
 *     <li>GET /v1/events: {@link #events}. Request có "event" -> results: temp = baseline + (1 - strength) * 10; replay: temp =
 *     baseline + 1, các biến khác như results.</li>
 *     <li>POST /v1/models/reload: như /health, đếm số lần gọi.</li>
 * </ul>
 */
public final class AiEngineStub {

    private static final ObjectMapper JSON = new ObjectMapper();

    public final List<String> loadedModelIds = new CopyOnWriteArrayList<>();
    public final AtomicInteger reloadCalls = new AtomicInteger();
    public final AtomicInteger simulateCalls = new AtomicInteger();
    /** Body GET /v1/events. */
    public volatile String events = "[]";
    /** Body request /v1/simulate gần nhất. */
    public volatile JsonNode lastSimulateRequest;
    /** Bật để mô phỏng engine không chạy (mọi endpoint 503). */
    public volatile boolean down = false;
    /** Khác 0: /v1/simulate trả mã HTTP này với {code: model.failed} (mô phỏng engine lỗi khi chạy). */
    public volatile int simulateStatus = 0;
    private final HttpServer server;

    private AiEngineStub(HttpServer server) {
        this.server = server;
    }

    public static AiEngineStub start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            AiEngineStub stub = new AiEngineStub(server);
            server.createContext("/health", stub::health);
            server.createContext("/v1/simulate", stub::simulate);
            server.createContext("/v1/events", stub::events);
            server.createContext("/v1/models/reload", stub::reload);
            server.start();
            return stub;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void reset() {
        loadedModelIds.clear();
        reloadCalls.set(0);
        simulateCalls.set(0);
        lastSimulateRequest = null;
        events = "[]";
        down = false;
        simulateStatus = 0;
    }

    private void health(HttpExchange ex) throws IOException {
        if (down) {
            send(ex, 503, "{\"code\":\"engine.down\"}");
            return;
        }
        send(ex, 200, healthBody());
    }

    private void events(HttpExchange ex) throws IOException {
        send(ex, down ? 503 : 200, down ? "{\"code\":\"engine.down\"}" : events);
    }

    private void reload(HttpExchange ex) throws IOException {
        reloadCalls.incrementAndGet();
        health(ex);
    }

    private void simulate(HttpExchange ex) throws IOException {
        simulateCalls.incrementAndGet();
        JsonNode req = JSON.readTree(ex.getRequestBody().readAllBytes());
        lastSimulateRequest = req;
        if (simulateStatus != 0) {
            send(ex, simulateStatus, "{\"code\":\"model.failed\",\"message\":\"boom\"}");
            return;
        }
        if (down || !loadedModelIds.contains(req.path("modelVersionId").asText())) {
            send(ex, 503, "{\"code\":\"model.unavailable\",\"message\":\"no model\"}");
            return;
        }
        double global = req.path("adjustments").path("global").path("temperature").asDouble(0);
        ObjectNode resp = JSON.createObjectNode();
        resp.put("modelVersionId", req.path("modelVersionId").asText());
        JsonNode event = req.path("event");
        if (event.isObject()) {
            addRegions(resp.putArray("results"), req, (1 - event.path("strength").asDouble()) * 10);
            addRegions(resp.putArray("replay"), req, 1);
        } else {
            addRegions(resp.putArray("results"), req, global);
        }
        send(ex, 200, JSON.writeValueAsString(resp));
    }

    /** Mỗi tỉnh: temp = baseline + delta (areas chứa tỉnh ghi đè delta). */
    private static void addRegions(ArrayNode out, JsonNode req, double defaultDelta) {
        for (JsonNode region : req.path("regions")) {
            ObjectNode r = out.addObject();
            String code = region.path("regionCode").asText();
            r.put("regionCode", code);
            double delta = defaultDelta;
            for (JsonNode area : req.path("adjustments").path("areas")) {
                for (JsonNode c : area.path("regionCodes")) {
                    if (!req.path("event").isObject() && code.equals(c.asText())
                            && area.path("params").has("temperature")) {
                        delta = area.path("params").path("temperature").asDouble();
                    }
                }
            }
            ArrayNode hours = r.putArray("hours");
            for (JsonNode b : region.path("baseline")) {
                ObjectNode h = hours.addObject();
                h.put("time", b.path("time").asText());
                double base = b.path("temp").isNumber() ? b.path("temp").asDouble() : 20;
                h.put("temp", base + delta);
                h.put("humidity", 70);
                h.put("precipitation", 1.5);
                h.put("windSpeed", 3);
                h.put("pressure", 1010);
                h.put("cloudCover", 40);
            }
        }
    }

    private String healthBody() throws IOException {
        ObjectNode body = JSON.createObjectNode();
        body.put("status", "UP");
        body.put("version", "0.1.0-test");
        ArrayNode models = body.putArray("loadedModels");
        for (String id : loadedModelIds) {
            models.addObject().put("id", id).put("name", "stub").put("version", "1").put("purpose", "SIMULATION");
        }
        return JSON.writeValueAsString(body);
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
